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
