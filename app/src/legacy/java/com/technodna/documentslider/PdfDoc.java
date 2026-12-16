package com.technodna.documentslider;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import com.shockwave.pdfium.PdfDocument;
import com.shockwave.pdfium.PdfiumCore;

import java.io.IOException;

/**
 * Dual-backend PDF renderer for Android 4.0+ (legacy flavor):
 * <ul>
 * <li>API 21+ uses Android's built-in {@link PdfRenderer} (via {@link Api21Backend}, never loaded on API &lt; 21).</li>
 * <li>API 14–20 uses {@link PdfiumCore} from {@code pdfium-android}.</li>
 * </ul>
 * Every native PDFium call runs under the single global {@link #LOCK} because PDFium is not thread-safe.
 */
public final class PdfDoc {
    public static final Object LOCK = new Object();

    /** Largest bitmap edge we ever create: older GPUs cannot draw textures bigger than 2048 px. */
    public static final int MAX_EDGE = 2048;

    private final ParcelFileDescriptor fd;
    private final Api21Backend api21;
    private final PdfiumCore pdfiumCore;
    private final PdfDocument pdfiumDoc;
    private boolean closed;
    public final int pageCount;

    private PdfDoc(ParcelFileDescriptor fd, Api21Backend api21) {
        this.fd = fd;
        this.api21 = api21;
        this.pdfiumCore = null;
        this.pdfiumDoc = null;
        this.pageCount = api21.pageCount;
    }

    private PdfDoc(ParcelFileDescriptor fd, PdfiumCore core, PdfDocument doc) {
        this.fd = fd;
        this.api21 = null;
        this.pdfiumCore = core;
        this.pdfiumDoc = doc;
        this.pageCount = core.getPageCount(doc);
    }

    public static PdfDoc open(Context c, Uri uri) throws IOException {
        ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(uri, "r");
        if (fd == null) throw new IOException("cannot open");
        synchronized (LOCK) {
            try {
                if (Build.VERSION.SDK_INT >= 21) {
                    return new PdfDoc(fd, new Api21Backend(fd));
                }
                PdfiumCore core = new PdfiumCore(c.getApplicationContext());
                PdfDocument doc = core.newDocument(fd);
                return new PdfDoc(fd, core, doc);
            } catch (IOException | RuntimeException e) {
                try {
                    fd.close();
                } catch (IOException ignored) {
                }
                throw new IOException(e);
            }
        }
    }

    /** Height / width ratio of a page. */
    public float ratio(int page) {
        synchronized (LOCK) {
            if (closed || page < 0 || page >= pageCount) return 1.414f;
            if (api21 != null) return api21.ratio(page);
            return pdfiumRatio(page);
        }
    }

    /** Renders a page at the given width (reduced if the height would exceed MAX_EDGE). */
    public Bitmap render(int page, int width) {
        synchronized (LOCK) {
            if (closed || page < 0 || page >= pageCount) return null;
            if (api21 != null) return api21.render(page, width);
            return pdfiumRender(page, width);
        }
    }

    /**
     * Renders a page so that its longer edge is about longEdge pixels (whole page fits, nothing is cropped).
     */
    public Bitmap renderFit(int page, int longEdge) {
        synchronized (LOCK) {
            if (closed || page < 0 || page >= pageCount) return null;
            if (api21 != null) return api21.renderFit(page, longEdge);
            float r = pdfiumRatio(page);
            int w = r > 1f ? Math.round(longEdge / r) : longEdge;
            return pdfiumRender(page, w);
        }
    }

    private float pdfiumRatio(int page) {
        if (!pdfiumDoc.hasPage(page)) pdfiumCore.openPage(pdfiumDoc, page);
        int pw = pdfiumCore.getPageWidthPoint(pdfiumDoc, page);
        int ph = pdfiumCore.getPageHeightPoint(pdfiumDoc, page);
        return pw <= 0 ? 1.414f : (float) ph / pw;
    }

    private Bitmap pdfiumRender(int page, int width) {
        try {
            float ratio = pdfiumRatio(page);
            int w = Math.max(1, Math.min(width, MAX_EDGE));
            int h = Math.max(1, Math.round(w * ratio));
            if (h > MAX_EDGE) {
                h = MAX_EDGE;
                w = Math.max(1, Math.round(h / ratio));
            }
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            pdfiumCore.renderPageBitmap(pdfiumDoc, b, page, 0, 0, w, h, true);
            return b;
        } catch (OutOfMemoryError oom) {
            return null;
        }
    }

    // ---- single-entry cache for slide mode: consecutive pages of one PDF reuse the same open document.
    private static String cachedKey;
    private static PdfDoc cachedDoc;

    private static PdfDoc cached(Context c, Uri uri) {
        String k = uri.toString();
        if (cachedDoc != null && !cachedDoc.closed && k.equals(cachedKey)) return cachedDoc;
        if (cachedDoc != null) cachedDoc.close();
        cachedDoc = null;
        cachedKey = null;
        try {
            cachedDoc = open(c, uri);
            cachedKey = k;
        } catch (IOException e) {
            return null;
        }
        return cachedDoc;
    }

    /** Page count of a PDF, or 0 if it cannot be opened (damaged / password protected). */
    public static int pageCountOf(Context c, Uri uri) {
        synchronized (LOCK) {
            PdfDoc d = cached(c, uri);
            return d == null ? 0 : d.pageCount;
        }
    }

    /** Opens (or reuses) the PDF and renders one page. Safe to call from any thread. */
    public static Bitmap renderCached(Context c, Uri uri, int page, int longEdge) {
        synchronized (LOCK) {
            PdfDoc d = cached(c, uri);
            return d == null ? null : d.renderFit(page, longEdge);
        }
    }

    public static void releaseCache() {
        synchronized (LOCK) {
            if (cachedDoc != null) cachedDoc.close();
            cachedDoc = null;
            cachedKey = null;
        }
    }

    public void close() {
        synchronized (LOCK) {
            if (closed) return;
            closed = true;
            if (api21 != null) {
                api21.close();
            } else if (pdfiumCore != null && pdfiumDoc != null) {
                try {
                    pdfiumCore.closeDocument(pdfiumDoc);
                } catch (Throwable ignored) {
                }
            }
            try {
                fd.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Isolated helper so Dalvik on API 14–20 never verifies PdfRenderer classes. */
    @TargetApi(21)
    private static final class Api21Backend {
        private final PdfRenderer renderer;
        final int pageCount;

        Api21Backend(ParcelFileDescriptor fd) throws IOException {
            this.renderer = new PdfRenderer(fd);
            this.pageCount = renderer.getPageCount();
        }

        float ratio(int page) {
            PdfRenderer.Page p = renderer.openPage(page);
            try {
                return p.getWidth() == 0 ? 1.414f : (float) p.getHeight() / p.getWidth();
            } finally {
                p.close();
            }
        }

        Bitmap render(int page, int width) {
            PdfRenderer.Page p = renderer.openPage(page);
            try {
                return renderPage(p, width);
            } finally {
                p.close();
            }
        }

        Bitmap renderFit(int page, int longEdge) {
            PdfRenderer.Page p = renderer.openPage(page);
            try {
                float ratio = p.getWidth() == 0 ? 1.414f : (float) p.getHeight() / p.getWidth();
                int w = ratio > 1f ? Math.round(longEdge / ratio) : longEdge;
                return renderPage(p, w);
            } finally {
                p.close();
            }
        }

        private static Bitmap renderPage(PdfRenderer.Page p, int width) {
            try {
                float ratio = p.getWidth() == 0 ? 1.414f : (float) p.getHeight() / p.getWidth();
                int w = Math.max(1, Math.min(width, MAX_EDGE));
                int h = Math.max(1, Math.round(w * ratio));
                if (h > MAX_EDGE) {
                    h = MAX_EDGE;
                    w = Math.max(1, Math.round(h / ratio));
                }
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return b;
            } catch (OutOfMemoryError oom) {
                return null;
            }
        }

        void close() {
            try {
                renderer.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
