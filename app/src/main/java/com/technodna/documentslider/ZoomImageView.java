package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/** ImageView with pinch-zoom, pan and double-tap. Lets the parent pager take over swipes when not zoomed / at an edge. */
public class ZoomImageView extends ImageView {
    private static final float MAX_ZOOM = 6f; // relative to the fit-to-screen scale

    private final Matrix matrix = new Matrix();
    private final float[] v = new float[9];
    private final RectF rect = new RectF();
    private float baseScale = 1f;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private Runnable tapListener;

    public ZoomImageView(Context c) {
        super(c);
        setScaleType(ScaleType.MATRIX);
        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                disallow(true);
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float cur = scale();
                float target = Math.max(baseScale * 0.95f, Math.min(baseScale * MAX_ZOOM, cur * d.getScaleFactor()));
                float f = target / cur;
                matrix.postScale(f, f, d.getFocusX(), d.getFocusY());
                clampAndApply();
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                if (scale() < baseScale) fit();
            }
        });
        gestureDetector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (scaleDetector.isInProgress() || !isZoomed()) return false;
                matrix.postTranslate(-dx, -dy);
                clampAndApply();
                RectF r = displayRect();
                boolean atEdge = (dx > 0 && r.right <= getWidth() + 1) || (dx < 0 && r.left >= -1);
                disallow(!atEdge);
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (isZoomed()) {
                    fit();
                } else {
                    float f = (baseScale * 2.5f) / scale();
                    matrix.postScale(f, f, e.getX(), e.getY());
                    clampAndApply();
                }
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (tapListener != null) tapListener.run();
                return true;
            }
        });
    }

    public void setTapListener(Runnable r) {
        tapListener = r;
    }

    private void disallow(boolean b) {
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(b);
    }

    private float scale() {
        matrix.getValues(v);
        return v[Matrix.MSCALE_X];
    }

    private boolean isZoomed() {
        return scale() > baseScale * 1.02f;
    }

    private RectF displayRect() {
        Drawable d = getDrawable();
        if (d == null) {
            rect.setEmpty();
            return rect;
        }
        rect.set(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        matrix.mapRect(rect);
        return rect;
    }

    private void clampAndApply() {
        RectF r = displayRect();
        float dx = 0, dy = 0;
        int vw = getWidth(), vh = getHeight();
        if (r.width() <= vw) dx = (vw - r.width()) / 2f - r.left;
        else if (r.left > 0) dx = -r.left;
        else if (r.right < vw) dx = vw - r.right;
        if (r.height() <= vh) dy = (vh - r.height()) / 2f - r.top;
        else if (r.top > 0) dy = -r.top;
        else if (r.bottom < vh) dy = vh - r.bottom;
        matrix.postTranslate(dx, dy);
        setImageMatrix(matrix);
    }

    /** Fit the whole image inside the view. */
    public void fit() {
        Drawable d = getDrawable();
        int vw = getWidth(), vh = getHeight();
        if (d == null || vw == 0 || vh == 0 || d.getIntrinsicWidth() <= 0) return;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        baseScale = Math.min(vw / dw, vh / dh);
        matrix.reset();
        matrix.postScale(baseScale, baseScale);
        matrix.postTranslate((vw - dw * baseScale) / 2f, (vh - dh * baseScale) / 2f);
        setImageMatrix(matrix);
    }

    @Override
    public void setImageBitmap(android.graphics.Bitmap bm) {
        super.setImageBitmap(bm);
        fit();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (getDrawable() == null) return true;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && isZoomed()) disallow(true);
        scaleDetector.onTouchEvent(e);
        gestureDetector.onTouchEvent(e);
        return true;
    }
}
