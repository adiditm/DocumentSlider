package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Async thumbnails (images + first page of PDFs) and full-size image decoding. */
public final class ThumbLoader {
    private static ThumbLoader inst;

    public static synchronized ThumbLoader get(Context c) {
        if (inst == null) inst = new ThumbLoader(c.getApplicationContext());
        return inst;
    }

    private final Context app;
    private final LruCache<String, Bitmap> cache;
    private final ExecutorService ex = Executors.newFixedThreadPool(3);

    private ThumbLoader(Context app) {
        this.app = app;
        int bytes = (int) Math.min(Runtime.getRuntime().maxMemory() / 8, 48L * 1024 * 1024);
        cache = new LruCache<String, Bitmap>(bytes) {
            @Override
            protected int sizeOf(String key, Bitmap b) {
                return b.getByteCount();
            }
        };
    }

    public void load(final MediaItem item, final ImageView iv, final int size) {
        final String key = item.uri + "@" + size;
        iv.setTag(R.id.tag_key, key);
        Bitmap hit = cache.get(key);
        if (hit != null) {
            iv.setImageBitmap(hit);
            return;
        }
        iv.setImageDrawable(null);
        ex.execute(new Runnable() {
            @Override
            public void run() {
                if (!key.equals(iv.getTag(R.id.tag_key))) return; // view was recycled for another item
                Bitmap b = item.pdf ? pdfThumb(app, item.uriObj(), size) : decode(app, item.uriObj(), size, true);
                if (b == null) return;
                cache.put(key, b);
                final Bitmap res = b;
                Bg.UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(iv.getTag(R.id.tag_key))) iv.setImageBitmap(res);
                    }
                });
            }
        });
    }

    static Bitmap pdfThumb(Context c, Uri uri, int width) {
        ParcelFileDescriptor fd = null;
        PdfRenderer r = null;
        try {
            fd = c.getContentResolver().openFileDescriptor(uri, "r");
            if (fd == null) return null;
            r = new PdfRenderer(fd);
            if (r.getPageCount() == 0) return null;
            PdfRenderer.Page p = r.openPage(0);
            try {
                int h = Math.max(1, (int) ((long) width * p.getHeight() / p.getWidth()));
                Bitmap b = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return b;
            } finally {
                p.close();
            }
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (r != null) r.close();
            } catch (Throwable ignored) {
            }
            try {
                if (fd != null) fd.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Decodes an image so that its smaller-than-needed side is still >= maxSide where possible.
     * Retries with a coarser sample size on OutOfMemoryError.
     */
    public static Bitmap decode(Context c, Uri uri, int maxSide, boolean thumb) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) return null;
            try {
                BitmapFactory.decodeStream(in, null, o);
            } finally {
                in.close();
            }
            int w = o.outWidth, h = o.outHeight;
            if (w <= 0 || h <= 0) return null;
            int sample = 1;
            while (w / (sample * 2) >= maxSide && h / (sample * 2) >= maxSide) sample *= 2;

            Bitmap bmp = null;
            for (int attempt = 0; attempt < 3 && bmp == null; attempt++) {
                BitmapFactory.Options d = new BitmapFactory.Options();
                d.inSampleSize = sample;
                if (thumb) d.inPreferredConfig = Bitmap.Config.RGB_565;
                InputStream in2 = c.getContentResolver().openInputStream(uri);
                if (in2 == null) return null;
                try {
                    bmp = BitmapFactory.decodeStream(in2, null, d);
                } catch (OutOfMemoryError oom) {
                    sample *= 2;
                } finally {
                    in2.close();
                }
            }
            if (bmp == null) return null;
            return applyExif(uri, bmp);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap applyExif(Uri uri, Bitmap bmp) {
        if (!"file".equals(uri.getScheme()) || uri.getPath() == null) return bmp;
        try {
            ExifInterface exif = new ExifInterface(uri.getPath());
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix m = new Matrix();
            switch (o) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    m.postRotate(90);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    m.postRotate(180);
                    break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    m.postRotate(270);
                    break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    m.postScale(-1, 1);
                    break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    m.postScale(1, -1);
                    break;
                default:
                    return bmp;
            }
            Bitmap r = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (r != bmp) bmp.recycle();
            return r;
        } catch (Throwable t) {
            return bmp;
        }
    }
}
