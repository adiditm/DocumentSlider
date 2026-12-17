package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/** ImageView with pinch-zoom, pan, double-tap, and freehand pencil annotation. */
public class ZoomImageView extends ImageView implements AnnotatableView {
    private static final float MAX_ZOOM = 6f; // relative to the fit-to-screen scale

    private final Matrix matrix = new Matrix();
    private final Matrix invMatrix = new Matrix();
    private final float[] v = new float[9];
    private final float[] ptBuf = new float[2];
    private final RectF rect = new RectF();
    private float baseScale = 1f;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final OverScroller scroller;
    private float lastFocusX, lastFocusY;
    private Runnable tapListener;

    private final Paint annPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path annPath = new Path();
    private String docKey;
    private int pageIndex;
    private boolean annotating;
    private int penColor = 0xFFE53935;
    private float penWidth = 0.007f;
    private List<AnnotationStore.Stroke> strokes = new ArrayList<>();
    private AnnotationStore.Stroke activeStroke;
    private boolean drawingStroke;
    private float lastViewX, lastViewY;

    public ZoomImageView(Context c) {
        super(c);
        setScaleType(ScaleType.MATRIX);
        scroller = new OverScroller(c);
        annPaint.setStrokeCap(Paint.Cap.ROUND);
        annPaint.setStrokeJoin(Paint.Join.ROUND);
        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                scroller.forceFinished(true);
                lastFocusX = d.getFocusX();
                lastFocusY = d.getFocusY();
                disallow(true);
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float cur = scale();
                float target = Math.max(baseScale * 0.95f, Math.min(baseScale * MAX_ZOOM, cur * d.getScaleFactor()));
                float f = target / cur;
                float fx = d.getFocusX(), fy = d.getFocusY();
                matrix.postScale(f, f, fx, fy);
                matrix.postTranslate(fx - lastFocusX, fy - lastFocusY);
                lastFocusX = fx;
                lastFocusY = fy;
                clampAndApply();
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                float cur = scale();
                if (cur < baseScale) {
                    float f = baseScale / cur;
                    matrix.postScale(f, f, getWidth() / 2f, getHeight() / 2f);
                    clampAndApply();
                }
            }
        });
        gestureDetector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                if (!scroller.isFinished()) scroller.forceFinished(true);
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (scaleDetector.isInProgress()) return false;
                RectF r = displayRect();
                boolean canX = canScrollX(r), canY = canScrollY(r);
                if (!canX && !canY) return false;
                if (!canX) {
                    if (Math.abs(dx) > Math.abs(dy)) {
                        disallow(false);
                        return false;
                    }
                    disallow(true);
                    matrix.postTranslate(0f, -dy);
                    clampAndApply();
                    return true;
                }
                matrix.postTranslate(-dx, -dy);
                clampAndApply();
                r = displayRect();
                boolean atEdge = (dx > 0 && r.right <= getWidth() + 1) || (dx < 0 && r.left >= -1);
                disallow(!atEdge);
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (scaleDetector.isInProgress()) return false;
                RectF r = displayRect();
                boolean canX = canScrollX(r), canY = canScrollY(r);
                if (!canX && !canY) return false;
                if (!canX && Math.abs(vx) > Math.abs(vy)) return false;
                int vw = getWidth(), vh = getHeight();
                int sx = Math.round(r.left), sy = Math.round(r.top);
                int minX = canX ? Math.round(vw - r.width()) : sx;
                int maxX = canX ? 0 : sx;
                int minY = canY ? Math.round(vh - r.height()) : sy;
                int maxY = canY ? 0 : sy;
                scroller.forceFinished(true);
                scroller.fling(sx, sy, canX ? Math.round(vx) : 0, canY ? Math.round(vy) : 0, minX, maxX, minY, maxY);
                postInvalidateCompat();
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

    public void bindAnnotation(String docKey, int pageIndex) {
        this.docKey = docKey;
        this.pageIndex = pageIndex;
        this.activeStroke = null;
        this.drawingStroke = false;
        this.strokes = docKey != null ? AnnotationStore.get(getContext()).getStrokes(docKey, pageIndex) : new ArrayList<AnnotationStore.Stroke>();
        invalidate();
    }

    public void clearBinding() {
        this.docKey = null;
        this.pageIndex = 0;
        this.activeStroke = null;
        this.drawingStroke = false;
        this.strokes.clear();
        invalidate();
    }

    @Override
    public void setAnnotationMode(boolean enabled, int color, float width) {
        this.annotating = enabled;
        this.penColor = color;
        this.penWidth = width;
        if (!enabled) {
            activeStroke = null;
            drawingStroke = false;
        }
        invalidate();
    }

    @Override
    public boolean undoAnnotation() {
        if (docKey == null) return false;
        if (!AnnotationStore.get(getContext()).undo(docKey, pageIndex)) return false;
        strokes = AnnotationStore.get(getContext()).getStrokes(docKey, pageIndex);
        invalidate();
        return true;
    }

    @Override
    public boolean clearAnnotations() {
        if (docKey == null) return false;
        if (!AnnotationStore.get(getContext()).clear(docKey, pageIndex)) return false;
        strokes.clear();
        activeStroke = null;
        invalidate();
        return true;
    }

    @Override
    public boolean hasAnnotations() {
        return docKey != null && AnnotationStore.get(getContext()).hasStrokes(docKey, pageIndex);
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

    private boolean canScrollX(RectF r) {
        return r.width() > getWidth() + 1f;
    }

    private boolean canScrollY(RectF r) {
        return r.height() > getHeight() + 1f;
    }

    private void postInvalidateCompat() {
        if (Build.VERSION.SDK_INT >= 16) postInvalidateOnAnimation();
        else postInvalidate();
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            RectF r = displayRect();
            if (!r.isEmpty()) {
                matrix.postTranslate(scroller.getCurrX() - r.left, scroller.getCurrY() - r.top);
                clampAndApply();
            }
            postInvalidateCompat();
        }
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

    /**
     * Fit the image to the view: in portrait fit completely inside the screen;
     * in landscape fit full width and start at the top so tall documents can scroll vertically.
     */
    public void fit() {
        scroller.forceFinished(true);
        Drawable d = getDrawable();
        int vw = getWidth(), vh = getHeight();
        if (d == null || vw == 0 || vh == 0 || d.getIntrinsicWidth() <= 0) return;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        boolean landscape = vw > vh;
        baseScale = landscape ? (vw / dw) : Math.min(vw / dw, vh / dh);
        float scaledW = dw * baseScale;
        float scaledH = dh * baseScale;
        float tx = (vw - scaledW) / 2f;
        float ty = (landscape && scaledH > vh) ? 0f : (vh - scaledH) / 2f;
        matrix.reset();
        matrix.postScale(baseScale, baseScale);
        matrix.postTranslate(tx, ty);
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
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Drawable d = getDrawable();
        if (d == null || (strokes.isEmpty() && activeStroke == null)) return;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;
        float sc = scale();
        canvas.save();
        canvas.clipRect(displayRect());
        for (int i = 0; i < strokes.size(); i++) {
            AnnotationStore.drawStroke(canvas, strokes.get(i), dw, dh, matrix, sc, annPaint, annPath, ptBuf);
        }
        if (activeStroke != null) {
            AnnotationStore.drawStroke(canvas, activeStroke, dw, dh, matrix, sc, annPaint, annPath, ptBuf);
        }
        canvas.restore();
    }

    private boolean mapToNormalized(float vx, float vy, float[] out, boolean checkBounds) {
        Drawable d = getDrawable();
        if (d == null) return false;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0 || !matrix.invert(invMatrix)) return false;
        ptBuf[0] = vx;
        ptBuf[1] = vy;
        invMatrix.mapPoints(ptBuf);
        float nx = ptBuf[0] / dw;
        float ny = ptBuf[1] / dh;
        if (checkBounds && (nx < -0.02f || nx > 1.02f || ny < -0.02f || ny > 1.02f)) return false;
        out[0] = AnnotationStore.clamp01(nx);
        out[1] = AnnotationStore.clamp01(ny);
        return true;
    }

    private void commitActiveStroke() {
        if (activeStroke != null && !activeStroke.points.isEmpty() && docKey != null) {
            strokes.add(activeStroke);
            AnnotationStore.get(getContext()).addStroke(docKey, pageIndex, activeStroke);
        }
        activeStroke = null;
        drawingStroke = false;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (getDrawable() == null) return true;
        if (annotating) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) disallow(true);
            scaleDetector.onTouchEvent(e);
            if (e.getPointerCount() >= 2 || scaleDetector.isInProgress()) {
                if (drawingStroke) {
                    if (activeStroke != null && activeStroke.points.size() > 2) commitActiveStroke();
                    else {
                        activeStroke = null;
                        drawingStroke = false;
                        invalidate();
                    }
                }
                return true;
            }
            float[] norm = new float[2];
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (mapToNormalized(e.getX(), e.getY(), norm, true)) {
                        activeStroke = new AnnotationStore.Stroke(penColor, penWidth);
                        activeStroke.points.add(norm);
                        drawingStroke = true;
                        lastViewX = e.getX();
                        lastViewY = e.getY();
                        invalidate();
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (drawingStroke && activeStroke != null) {
                        float dx = e.getX() - lastViewX, dy = e.getY() - lastViewY;
                        if (dx * dx + dy * dy >= 4f && mapToNormalized(e.getX(), e.getY(), norm, false)) {
                            activeStroke.points.add(norm);
                            lastViewX = e.getX();
                            lastViewY = e.getY();
                            invalidate();
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (drawingStroke && activeStroke != null) {
                        if (mapToNormalized(e.getX(), e.getY(), norm, false)) {
                            float[] last = activeStroke.points.get(activeStroke.points.size() - 1);
                            if (Math.abs(last[0] - norm[0]) > 1e-4f || Math.abs(last[1] - norm[1]) > 1e-4f) {
                                activeStroke.points.add(norm);
                            }
                        }
                        commitActiveStroke();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    activeStroke = null;
                    drawingStroke = false;
                    invalidate();
                    break;
                default:
                    break;
            }
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && canScrollX(displayRect())) disallow(true);
        scaleDetector.onTouchEvent(e);
        gestureDetector.onTouchEvent(e);
        return true;
    }
}
