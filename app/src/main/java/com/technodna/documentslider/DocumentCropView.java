package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Interactive 4-corner / 4-edge document cropper with a live magnifier loupe.
 * Normalized corner order: 0=TL, 1=TR, 2=BR, 3=BL.
 */
public class DocumentCropView extends View {
    private static final float MIN_SPAN = 0.08f;
    private static final int HANDLE_NONE = -1;
    private static final int HANDLE_MOVE_ALL = 8;

    private Bitmap bitmap;
    private final RectF imgRect = new RectF();
    private final float[] pts = new float[8]; // TL, TR, BR, BL in normalized [0..1]

    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint scrimPaint = new Paint();
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint loupeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint loupeCrossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path scrimPath = new Path();
    private final Path quadPath = new Path();
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();

    private final float density;
    private int activeHandle = HANDLE_NONE;
    private float lastX, lastY;
    private float touchViewX, touchViewY;

    public DocumentCropView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(0xFF11161D);

        scrimPaint.setColor(0x99000000);
        scrimPaint.setStyle(Paint.Style.FILL);
        scrimPath.setFillType(Path.FillType.EVEN_ODD);

        linePaint.setColor(0xFF2DD4BF);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Math.max(2f, 2.5f * density));

        gridPaint.setColor(0x55FFFFFF);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(Math.max(1f, 1f * density));

        handleFillPaint.setColor(Color.WHITE);
        handleFillPaint.setStyle(Paint.Style.FILL);

        handleStrokePaint.setColor(0xFF0D9488);
        handleStrokePaint.setStyle(Paint.Style.STROKE);
        handleStrokePaint.setStrokeWidth(Math.max(2f, 2.5f * density));

        loupeBgPaint.setColor(0xFF0F172A);
        loupeBgPaint.setStyle(Paint.Style.FILL);

        loupeCrossPaint.setColor(0xFFEF4444);
        loupeCrossPaint.setStyle(Paint.Style.STROKE);
        loupeCrossPaint.setStrokeWidth(Math.max(1.5f, 1.5f * density));

        resetInset();
    }

    public void setBitmap(Bitmap b, boolean resetQuad) {
        this.bitmap = b;
        if (resetQuad) resetInset();
        computeImgRect();
        invalidate();
    }

    public void resetInset() {
        setQuad(0.05f, 0.05f, 0.95f, 0.05f, 0.95f, 0.95f, 0.05f, 0.95f);
    }

    public void selectFull() {
        setQuad(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f);
    }

    private void setQuad(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3) {
        pts[0] = x0;
        pts[1] = y0;
        pts[2] = x1;
        pts[3] = y1;
        pts[4] = x2;
        pts[5] = y2;
        pts[6] = x3;
        pts[7] = y3;
        invalidate();
    }

    public float[] getNormalizedCorners() {
        float[] copy = new float[8];
        System.arraycopy(pts, 0, copy, 0, 8);
        return copy;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        computeImgRect();
    }

    private void computeImgRect() {
        int vw = getWidth(), vh = getHeight();
        if (bitmap == null || vw <= 0 || vh <= 0 || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            imgRect.setEmpty();
            return;
        }
        float pad = 18f * density;
        float aw = Math.max(1f, vw - 2f * pad);
        float ah = Math.max(1f, vh - 2f * pad);
        float bw = bitmap.getWidth(), bh = bitmap.getHeight();
        float s = Math.min(aw / bw, ah / bh);
        float dw = bw * s, dh = bh * s;
        float l = (vw - dw) / 2f, t = (vh - dh) / 2f;
        imgRect.set(l, t, l + dw, t + dh);
    }

    private float vx(int corner) {
        return imgRect.left + pts[corner * 2] * imgRect.width();
    }

    private float vy(int corner) {
        return imgRect.top + pts[corner * 2 + 1] * imgRect.height();
    }

    private float edgeMidX(int edge) {
        int a = edge - 4, b = (a + 1) % 4;
        return (vx(a) + vx(b)) * 0.5f;
    }

    private float edgeMidY(int edge) {
        int a = edge - 4, b = (a + 1) % 4;
        return (vy(a) + vy(b)) * 0.5f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null || bitmap.isRecycled() || imgRect.isEmpty()) return;

        canvas.drawBitmap(bitmap, null, imgRect, bmpPaint);

        float x0 = vx(0), y0 = vy(0);
        float x1 = vx(1), y1 = vy(1);
        float x2 = vx(2), y2 = vy(2);
        float x3 = vx(3), y3 = vy(3);

        quadPath.reset();
        quadPath.moveTo(x0, y0);
        quadPath.lineTo(x1, y1);
        quadPath.lineTo(x2, y2);
        quadPath.lineTo(x3, y3);
        quadPath.close();

        scrimPath.reset();
        scrimPath.addRect(imgRect, Path.Direction.CW);
        scrimPath.addPath(quadPath);
        canvas.drawPath(scrimPath, scrimPaint);

        // 3x3 alignment guides inside the quad
        for (int i = 1; i <= 2; i++) {
            float f = i / 3f;
            float lx = x0 + (x3 - x0) * f, ly = y0 + (y3 - y0) * f;
            float rx = x1 + (x2 - x1) * f, ry = y1 + (y2 - y1) * f;
            canvas.drawLine(lx, ly, rx, ry, gridPaint);

            float tx = x0 + (x1 - x0) * f, ty = y0 + (y1 - y0) * f;
            float bx = x3 + (x2 - x3) * f, by = y3 + (y2 - y3) * f;
            canvas.drawLine(tx, ty, bx, by, gridPaint);
        }

        canvas.drawPath(quadPath, linePaint);

        // 4 edge midpoint pills
        float er = 7f * density;
        for (int e = 4; e < 8; e++) {
            float mx = edgeMidX(e), my = edgeMidY(e);
            canvas.drawCircle(mx, my, er, handleFillPaint);
            canvas.drawCircle(mx, my, er, handleStrokePaint);
        }

        // 4 corner handles
        float cr = 11f * density;
        for (int c = 0; c < 4; c++) {
            float cx = vx(c), cy = vy(c);
            canvas.drawCircle(cx, cy, c == activeHandle ? cr * 1.2f : cr, handleFillPaint);
            canvas.drawCircle(cx, cy, c == activeHandle ? cr * 1.2f : cr, handleStrokePaint);
        }

        // Magnifier loupe while dragging a corner or edge
        if (activeHandle >= 0 && activeHandle <= 7) {
            drawLoupe(canvas);
        }
    }

    private void drawLoupe(Canvas canvas) {
        float hx, hy;
        if (activeHandle < 4) {
            hx = pts[activeHandle * 2];
            hy = pts[activeHandle * 2 + 1];
        } else {
            int a = activeHandle - 4, b = (a + 1) % 4;
            hx = (pts[a * 2] + pts[b * 2]) * 0.5f;
            hy = (pts[a * 2 + 1] + pts[b * 2 + 1]) * 0.5f;
        }
        int bw = bitmap.getWidth(), bh = bitmap.getHeight();
        int px = Math.round(hx * bw);
        int py = Math.round(hy * bh);
        int halfSrc = Math.max(24, Math.min(bw, bh) / 10);
        srcRect.set(
                Math.max(0, px - halfSrc),
                Math.max(0, py - halfSrc),
                Math.min(bw, px + halfSrc),
                Math.min(bh, py + halfSrc));
        if (srcRect.width() < 8 || srcRect.height() < 8) return;

        float sz = 108f * density;
        float margin = 14f * density;
        boolean fingerTopLeft = touchViewX < sz + margin * 2.5f && touchViewY < sz + margin * 2.5f;
        float left = fingerTopLeft ? (getWidth() - sz - margin) : margin;
        dstRect.set(left, margin, left + sz, margin + sz);

        canvas.drawRect(dstRect, loupeBgPaint);
        canvas.drawBitmap(bitmap, srcRect, dstRect, bmpPaint);
        canvas.drawRect(dstRect, linePaint);

        // Exact crosshair mapped inside srcRect
        float cx = dstRect.left + ((float) (px - srcRect.left) / srcRect.width()) * dstRect.width();
        float cy = dstRect.top + ((float) (py - srcRect.top) / srcRect.height()) * dstRect.height();
        float arm = 12f * density;
        canvas.drawLine(cx - arm, cy, cx + arm, cy, loupeCrossPaint);
        canvas.drawLine(cx, cy - arm, cx, cy + arm, loupeCrossPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null || imgRect.isEmpty()) return false;
        int action = e.getActionMasked();
        touchViewX = e.getX();
        touchViewY = e.getY();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                activeHandle = findHandle(e.getX(), e.getY());
                lastX = e.getX();
                lastY = e.getY();
                invalidate();
                return activeHandle != HANDLE_NONE;

            case MotionEvent.ACTION_MOVE:
                if (activeHandle == HANDLE_NONE) return false;
                float dx = (e.getX() - lastX) / imgRect.width();
                float dy = (e.getY() - lastY) / imgRect.height();
                lastX = e.getX();
                lastY = e.getY();
                applyDrag(dx, dy);
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                activeHandle = HANDLE_NONE;
                invalidate();
                return true;

            default:
                return false;
        }
    }

    private int findHandle(float x, float y) {
        float cornerHit = 32f * density;
        int best = HANDLE_NONE;
        float bestDist = cornerHit * cornerHit;
        for (int c = 0; c < 4; c++) {
            float dx = x - vx(c), dy = y - vy(c);
            float d2 = dx * dx + dy * dy;
            if (d2 <= bestDist) {
                bestDist = d2;
                best = c;
            }
        }
        if (best != HANDLE_NONE) return best;

        float edgeHit = 28f * density;
        bestDist = edgeHit * edgeHit;
        for (int e = 4; e < 8; e++) {
            float dx = x - edgeMidX(e), dy = y - edgeMidY(e);
            float d2 = dx * dx + dy * dy;
            if (d2 <= bestDist) {
                bestDist = d2;
                best = e;
            }
        }
        if (best != HANDLE_NONE) return best;

        return pointInQuad(x, y) ? HANDLE_MOVE_ALL : HANDLE_NONE;
    }

    private boolean pointInQuad(float px, float py) {
        boolean inside = false;
        for (int i = 0, j = 3; i < 4; j = i++) {
            float xi = vx(i), yi = vy(i);
            float xj = vx(j), yj = vy(j);
            boolean intersect = ((yi > py) != (yj > py))
                    && (px < (xj - xi) * (py - yi) / (yj - yi + 1e-6f) + xi);
            if (intersect) inside = !inside;
        }
        return inside;
    }

    private void applyDrag(float dx, float dy) {
        if (activeHandle >= 0 && activeHandle < 4) {
            int ix = activeHandle * 2, iy = ix + 1;
            float nx = clamp01(pts[ix] + dx);
            float ny = clamp01(pts[iy] + dy);
            float[] cand = pts.clone();
            cand[ix] = nx;
            cand[iy] = ny;
            if (isValidQuad(cand)) {
                System.arraycopy(cand, 0, pts, 0, 8);
                return;
            }
            // Slide along one axis if diagonal movement crossed a constraint
            cand[ix] = nx;
            cand[iy] = pts[iy];
            if (isValidQuad(cand)) {
                pts[ix] = nx;
                return;
            }
            cand[ix] = pts[ix];
            cand[iy] = ny;
            if (isValidQuad(cand)) {
                pts[iy] = ny;
            }
            return;
        }

        if (activeHandle >= 4 && activeHandle < 8) {
            float[] cand = pts.clone();
            if (activeHandle == 4) { // top edge (TL, TR)
                float minD = Math.max(-cand[1], -cand[3]);
                float maxD = Math.min(cand[7] - cand[1], cand[5] - cand[3]) - MIN_SPAN;
                float d = Math.max(minD, Math.min(maxD, dy));
                cand[1] += d;
                cand[3] += d;
            } else if (activeHandle == 6) { // bottom edge (BR, BL)
                float minD = Math.max(cand[1] - cand[7], cand[3] - cand[5]) + MIN_SPAN;
                float maxD = Math.min(1f - cand[5], 1f - cand[7]);
                float d = Math.max(minD, Math.min(maxD, dy));
                cand[5] += d;
                cand[7] += d;
            } else if (activeHandle == 7) { // left edge (BL, TL)
                float minD = Math.max(-cand[0], -cand[6]);
                float maxD = Math.min(cand[2] - cand[0], cand[4] - cand[6]) - MIN_SPAN;
                float d = Math.max(minD, Math.min(maxD, dx));
                cand[0] += d;
                cand[6] += d;
            } else { // right edge (TR, BR)
                float minD = Math.max(cand[0] - cand[2], cand[6] - cand[4]) + MIN_SPAN;
                float maxD = Math.min(1f - cand[2], 1f - cand[4]);
                float d = Math.max(minD, Math.min(maxD, dx));
                cand[2] += d;
                cand[4] += d;
            }
            if (isValidQuad(cand)) {
                System.arraycopy(cand, 0, pts, 0, 8);
            }
            return;
        }

        if (activeHandle == HANDLE_MOVE_ALL) {
            float minX = 1f, maxX = 0f, minY = 1f, maxY = 0f;
            for (int i = 0; i < 4; i++) {
                minX = Math.min(minX, pts[i * 2]);
                maxX = Math.max(maxX, pts[i * 2]);
                minY = Math.min(minY, pts[i * 2 + 1]);
                maxY = Math.max(maxY, pts[i * 2 + 1]);
            }
            float sdx = Math.max(-minX, Math.min(1f - maxX, dx));
            float sdy = Math.max(-minY, Math.min(1f - maxY, dy));
            for (int i = 0; i < 4; i++) {
                pts[i * 2] += sdx;
                pts[i * 2 + 1] += sdy;
            }
        }
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static boolean isValidQuad(float[] q) {
        // Must remain strictly clockwise (positive screen-space cross products) and non-degenerate
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4, k = (i + 2) % 4;
            float ax = q[j * 2] - q[i * 2];
            float ay = q[j * 2 + 1] - q[i * 2 + 1];
            float bx = q[k * 2] - q[j * 2];
            float by = q[k * 2 + 1] - q[j * 2 + 1];
            if (ax * by - ay * bx <= 0.004f) return false;
            if (Math.hypot(ax, ay) < MIN_SPAN) return false;
        }
        return true;
    }

    /** Warps the selected 4-corner region of {@code src} into an upright rectangular bitmap. */
    public static Bitmap cropPerspective(Bitmap src, float[] norm, int maxOutEdge) {
        if (src == null || norm == null || norm.length < 8) return null;
        float w = src.getWidth(), h = src.getHeight();
        PointF tl = new PointF(norm[0] * w, norm[1] * h);
        PointF tr = new PointF(norm[2] * w, norm[3] * h);
        PointF br = new PointF(norm[4] * w, norm[5] * h);
        PointF bl = new PointF(norm[6] * w, norm[7] * h);

        float topW = dist(tl, tr), botW = dist(bl, br);
        float leftH = dist(tl, bl), rightH = dist(tr, br);
        int outW = Math.max(16, Math.round(Math.max(topW, botW)));
        int outH = Math.max(16, Math.round(Math.max(leftH, rightH)));
        int longest = Math.max(outW, outH);
        if (longest > maxOutEdge) {
            float scale = (float) maxOutEdge / longest;
            outW = Math.max(16, Math.round(outW * scale));
            outH = Math.max(16, Math.round(outH * scale));
        }

        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        out.eraseColor(Color.WHITE);
        Matrix m = new Matrix();
        float[] srcPts = {tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y};
        float[] dstPts = {0f, 0f, outW, 0f, outW, outH, 0f, outH};
        m.setPolyToPoly(srcPts, 0, dstPts, 0, 4);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, m, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    private static float dist(PointF a, PointF b) {
        return (float) Math.hypot(b.x - a.x, b.y - a.y);
    }
}
