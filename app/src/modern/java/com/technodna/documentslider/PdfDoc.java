package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.IOException;

/**
 * Wrapper around PdfRenderer.
 * <p>
 * IMPORTANT: PDFium inside Android's PdfRenderer is NOT safe to use from several threads at once, not even
 * with separate PdfRenderer instances (native SIGSEGV on Android 5.x). Every PdfRenderer call in the app
 * therefore runs under the single global {@link #LOCK}.
 */
public final class PdfDoc {
    public static final Object LOCK = new Object();

    /** Largest bitmap edge we ever create: older GPUs cannot draw textures bigger than 2048 px. */
    public static final int MAX_EDGE = 2048;

    private final ParcelFileDescriptor fd;
    private final PdfRenderer renderer;
    private boolean closed;
    public final int pageCount;

    private PdfDoc(ParcelFileDescriptor fd, PdfRenderer r) {
        this.fd = fd;
        this.renderer = r;
        this.pageCount = r.getPageCount();
    }

    public static PdfDoc open(Context c, Uri uri) throws IOException {
        ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(uri, "r");
        if (fd == null) throw new IOException("cannot open");
        synchronized (LOCK) {
            try {
                return new PdfDoc(fd, new PdfRenderer(fd));
            } catch (IOException | RuntimeException e) {
                fd.close();
                throw new IOException(e);
            }
        }
    }

    /** Height / width ratio of a page. */
    public float ratio(int page) {
        synchronized (LOCK) {
            if (closed || page < 0 || page >= pageCount) return 1.414f;
            PdfRenderer.Page p = renderer.openPage(page);
            try {
                return p.getWidth() == 0 ? 1.414f : (float) p.getHeight() / p.getWidth();
            } finally {
                p.close();
            }
        }
    }

    /** Renders a page at the given width (reduced if the height would exceed MAX_EDGE). */
    public Bitmap render(int page, int width) {
        synchronized (LOCK) {
            if (closed || page < 0 || page >= pageCount) return null;
            PdfRenderer.Page p = renderer.openPage(page);
            try {
                return renderPage(p, width);
            } finally {
                p.close();
            }
        }
    }

    /** Must be called with LOCK held and an open page. */
    static Bitmap renderPage(PdfRenderer.Page p, int width) {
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

    /**
     * Renders a page so that its longer edge is about longEdge pixels (whole page fits, nothing is cropped).
     */
    public Bitmap renderFit(int page, int longEdge) {
        synchronized (LOCK) {
            if (closed || page < 0 || page >= pageCount) return null;
            PdfRenderer.Page p = renderer.openPage(page);
            try {
                float ratio = p.getWidth() == 0 ? 1.414f : (float) p.getHeight() / p.getWidth();
                int w = ratio > 1f ? Math.round(longEdge / ratio) : longEdge;
                return renderPage(p, w);
            } finally {
                p.close();
            }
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
            try {
                renderer.close();
            } catch (Throwable ignored) {
            }
            try {
                fd.close();
            } catch (IOException ignored) {
            }
        }
    }
}
