package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.IOException;

/** Thread-safe wrapper around PdfRenderer (which only allows one open page at a time). */
public final class PdfDoc {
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
        try {
            return new PdfDoc(fd, new PdfRenderer(fd));
        } catch (IOException | RuntimeException e) {
            fd.close();
            throw new IOException(e);
        }
    }

    /** Height / width ratio of a page. */
    public synchronized float ratio(int page) {
        if (closed || page < 0 || page >= pageCount) return 1.414f;
        PdfRenderer.Page p = renderer.openPage(page);
        try {
            return p.getWidth() == 0 ? 1.414f : (float) p.getHeight() / p.getWidth();
        } finally {
            p.close();
        }
    }

    public synchronized Bitmap render(int page, int width) {
        if (closed || page < 0 || page >= pageCount) return null;
        PdfRenderer.Page p = renderer.openPage(page);
        try {
            int h = Math.max(1, (int) ((long) width * p.getHeight() / p.getWidth()));
            Bitmap b = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return b;
        } catch (OutOfMemoryError oom) {
            return null;
        } finally {
            p.close();
        }
    }

    public synchronized void close() {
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
