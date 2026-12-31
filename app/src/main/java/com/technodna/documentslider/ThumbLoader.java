package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Async thumbnails (images + first page of PDFs) and full-size image decoding. */
public final class ThumbLoader {
    private static ThumbLoader inst;

    public static synchronized ThumbLoader get(Context c) {
        if (inst == null) inst = new ThumbLoader(c.getApplicationContext());
        return inst;
    }

    private final Context app;
    private final LruCache<String, Bitmap> cache;
    // LIFO queue so fast scrolling across 1,000+ PDFs prioritizes currently visible thumbnails first
    private final ExecutorService ex = new ThreadPoolExecutor(
            3, 3, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingDeque<Runnable>() {
        @Override
        public boolean offer(Runnable r) {
            return offerFirst(r);
        }
    });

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

    public void evictUri(String uri) {
        if (uri == null) return;
        String prefix = uri + "@";
        for (String key : cache.snapshot().keySet()) {
            if (key.startsWith(prefix)) cache.remove(key);
        }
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
        final WeakReference<ImageView> ivRef = new WeakReference<>(iv);
        ex.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ImageView target = ivRef.get();
                    if (target == null || !key.equals(target.getTag(R.id.tag_key))) return; // recycled
                    Bitmap b = item.pdf ? pdfThumb(app, item.uriObj(), size)
                            : item.doc ? docThumb(item, size) : decode(app, item.uriObj(), size, true);
                    if (b == null) return;
                    cache.put(key, b);
                    final Bitmap res = b;
                    Bg.UI.post(new Runnable() {
                        @Override
                        public void run() {
                            ImageView v = ivRef.get();
                            if (v != null && key.equals(v.getTag(R.id.tag_key))) v.setImageBitmap(res);
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** Generated "Word document" tile (blue page with a text-lines motif and the extension). */
    static Bitmap docThumb(MediaItem item, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        c.drawColor(0xFFE3EAF4);
        float pw = size * 0.56f, ph = size * 0.74f, l = (size - pw) / 2f, t = size * 0.10f;
        p.setColor(Color.WHITE);
        c.drawRect(l, t, l + pw, t + ph, p);
        p.setColor(0xFF2B579A);
        c.drawRect(l, t, l + pw, t + ph * 0.22f, p);
        p.setColor(0xFFB8C4D9);
        for (int i = 0; i < 6; i++) {
            float y = t + ph * (0.32f + i * 0.11f);
            c.drawRect(l + pw * 0.12f, y, l + pw * (i == 5 ? 0.55f : 0.88f), y + ph * 0.04f, p);
        }
        p.setColor(Color.WHITE);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setFakeBoldText(true);
        p.setTextSize(size * 0.11f);
        String ext = item.name.toLowerCase(java.util.Locale.ROOT).endsWith(".docx") ? "DOCX" : "DOC";
        c.drawText(ext, size / 2f, t + ph * 0.16f, p);
        return b;
    }

    static Bitmap pdfThumb(Context c, Uri uri, int width) {
        PdfDoc doc = null;
        try {
            doc = PdfDoc.open(c, uri); // all PdfRenderer work is serialised inside PdfDoc (global lock)
            if (doc.pageCount == 0) return null;
            return doc.render(0, width);
        } catch (Throwable t) {
            return null;
        } finally {
            if (doc != null) doc.close();
        }
    }

    /**
     * Decodes an image so that its smaller-than-needed side is still >= maxSide where possible.
     * Retries with a coarser sample size on OutOfMemoryError.
     */
    public static Bitmap decode(Context c, Uri uri, int maxSide, boolean thumb) {
        // never exceed the GPU texture limit of older devices (2048), or the image draws as nothing
        return decodeWithLimit(c, uri, maxSide, PdfDoc.MAX_EDGE, thumb);
    }

    /** Decodes an image bounded by {@code maxEdgeLimit} on its longer edge, applying EXIF orientation. */
    public static Bitmap decodeWithLimit(Context c, Uri uri, int maxSide, int maxEdgeLimit, boolean thumb) {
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
            while (Math.max(w, h) / sample > maxEdgeLimit) sample *= 2;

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

    public static Bitmap applyExif(Uri uri, Bitmap bmp) {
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
