package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.net.Uri;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shows one PDF as a vertical stack of pages.
 * <ul>
 * <li>Vertical drag scrolls through the pages (a normal RecyclerView).</li>
 * <li>Pinch / double-tap zooms by widening the page list (pages are re-rendered sharper); horizontal
 * panning is done by translating the list. At zoom 1 or at the pan edge, horizontal swipes go to the
 * parent ViewPager so the user can move to the next / previous document.</li>
 * </ul>
 */
public class PdfZoomLayout extends FrameLayout implements AnnotatableView {
    public interface PageListener {
        void onPage(int page, int count);
    }

    private static final float MAX_ZOOM = 4f;
    private static final int MAX_RENDER_WIDTH = PdfDoc.MAX_EDGE; // GPU texture limit on old devices

    private final RecyclerView rv;
    private final LinearLayoutManager lm;
    private final PagesAdapter adapter = new PagesAdapter();
    private final TextView msg;
    private final int gap;
    private final int slop;

    private PdfDoc doc;
    private float[] ratios = new float[0];
    private volatile int generation;
    private ExecutorService ex;
    private LruCache<String, Bitmap> cache;

    private float zoom = 1f;
    private float panX = 0f;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector tapDetector;
    private float live = 1f, pinchFx, pinchFy;
    private boolean didPinch;
    private float downX, downY, lastX, lastY;
    private VelocityTracker vt;

    private Runnable tapListener;
    private PageListener pageListener;

    private String docKey;
    private boolean annotating;
    private int penColor = 0xFFE53935;
    private float penWidth = 0.007f;
    private AnnotatedPageView activePageView;
    private AnnotationStore.Stroke activeStroke;
    private boolean drawingStroke;
    private float lastAnnX, lastAnnY;
    private int lastDrawnPage = -1;

    public PdfZoomLayout(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        gap = Math.round(6 * d);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setBackgroundColor(0xFF3A3A3A);

        rv = new RecyclerView(c);
        lm = new LinearLayoutManager(c);
        rv.setLayoutManager(lm);
        rv.setAdapter(adapter);
        rv.setOverScrollMode(OVER_SCROLL_NEVER);
        rv.setItemViewCacheSize(2);
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView r, int dx, int dy) {
                reportPage();
            }
        });
        addView(rv, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        msg = new TextView(c);
        msg.setTextColor(Color.WHITE);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(48, 48, 48, 48);
        msg.setVisibility(GONE);
        addView(msg, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector sd) {
                didPinch = true;
                live = 1f;
                pinchFx = sd.getFocusX();
                pinchFy = sd.getFocusY();
                rv.setPivotX(pinchFx + panX);
                rv.setPivotY(pinchFy);
                disallow(true);
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector sd) {
                float nz = zoom * live * sd.getScaleFactor();
                nz = Math.max(1f, Math.min(MAX_ZOOM, nz));
                live = nz / zoom;
                rv.setScaleX(live);
                rv.setScaleY(live);
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector sd) {
                float nz = zoom * live;
                rv.setScaleX(1f);
                rv.setScaleY(1f);
                live = 1f;
                if (nz < 1.05f) nz = 1f;
                if (Math.abs(nz - zoom) > 0.01f) setZoom(nz, pinchFx, pinchFy);
            }
        });
        tapDetector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (tapListener != null) tapListener.run();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                setZoom(zoom > 1.05f ? 1f : 2.5f, e.getX(), e.getY());
                return true;
            }
        });
    }

    public void setTapListener(Runnable r) {
        tapListener = r;
    }

    public void setPageListener(PageListener l) {
        pageListener = l;
    }

    /** Page (0-based) to scroll to after the next open(); used when switching from slide to scroll mode. */
    public void setStartPage(int p) {
        startPage = p;
    }

    private int startPage;

    // ------------------------------------------------------------------ lifecycle

    public void open(final Uri uri) {
        release();
        docKey = uri != null ? uri.toString() : null;
        final int gen = ++generation;
        zoom = 1f;
        panX = 0f;
        rv.setTranslationX(0);
        msg.setVisibility(GONE);
        long bytes = Math.min(Runtime.getRuntime().maxMemory() / 5, 96L * 1024 * 1024);
        cache = new LruCache<String, Bitmap>((int) bytes) {
            @Override
            protected int sizeOf(String k, Bitmap b) {
                return b.getByteCount();
            }
        };
        ex = Executors.newSingleThreadExecutor();
        final Context ctx = getContext();
        try {
            ex.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        final PdfDoc d = PdfDoc.open(ctx, uri);
                        final float r0 = d.pageCount > 0 ? d.ratio(0) : 1.414f;
                        post(new Runnable() {
                            @Override
                            public void run() {
                                if (gen != generation) {
                                    closeAsync(d);
                                    return;
                                }
                                doc = d;
                                ratios = new float[d.pageCount];
                                for (int i = 0; i < ratios.length; i++) ratios[i] = r0;
                                if (d.pageCount == 0) showMessage(Lang.t(ctx, "Empty PDF", "PDF kosong"));
                                applyWidth(0f);
                                if (startPage > 0 && startPage < d.pageCount) lm.scrollToPositionWithOffset(startPage, 0);
                                startPage = 0;
                                post(new Runnable() {
                                    @Override
                                    public void run() {
                                        reportPage();
                                    }
                                });
                            }
                        });
                    } catch (final Throwable t) {
                        post(new Runnable() {
                            @Override
                            public void run() {
                                if (gen == generation) {
                                    showMessage(Lang.t(ctx,
                                            "Cannot open this PDF\n(corrupted or password-protected)",
                                            "Tidak dapat membuka PDF ini\n(file rusak atau dikunci kata sandi)"));
                                }
                            }
                        });
                    }
                }
            });
        } catch (Exception ignored) {
        }
        adapter.notifyDataSetChanged();
    }

    public void release() {
        generation++;
        docKey = null;
        activePageView = null;
        activeStroke = null;
        drawingStroke = false;
        lastDrawnPage = -1;
        if (ex != null) {
            ex.shutdownNow();
            ex = null;
        }
        PdfDoc d = doc;
        doc = null;
        ratios = new float[0];
        if (cache != null) cache.evictAll();
        if (d != null) closeAsync(d);
        adapter.notifyDataSetChanged();
    }

    private static void closeAsync(final PdfDoc d) {
        Bg.IO.execute(new Runnable() {
            @Override
            public void run() {
                d.close();
            }
        });
    }

    private void showMessage(String s) {
        msg.setText(s);
        msg.setVisibility(VISIBLE);
    }

    // ------------------------------------------------------------------ zoom / pan

    private float maxPan() {
        return Math.max(0f, getWidth() * (zoom - 1f));
    }

    private void applyWidth(float newPan) {
        int w = Math.round(getWidth() * zoom);
        if (getWidth() > 0) {
            ViewGroup.LayoutParams lp = rv.getLayoutParams();
            if (lp.width != w) {
                lp.width = w;
                rv.setLayoutParams(lp);
            }
        }
        panX = Math.max(0f, Math.min(maxPan(), newPan));
        rv.setTranslationX(-panX);
        adapter.notifyDataSetChanged();
    }

    private void setZoom(float nz, float fx, float fy) {
        nz = Math.max(1f, Math.min(MAX_ZOOM, nz));
        if (Math.abs(nz - zoom) < 0.001f) return;
        float ratio = nz / zoom;
        View under = rv.findChildViewUnder(fx + panX, fy);
        int pos;
        int top = 0;
        if (under != null) {
            pos = rv.getChildAdapterPosition(under);
            top = under.getTop();
        } else {
            pos = lm.findFirstVisibleItemPosition();
            View f = pos >= 0 ? lm.findViewByPosition(pos) : null;
            if (f != null) top = f.getTop();
        }
        zoom = nz;
        applyWidth((panX + fx) * ratio - fx);
        if (pos >= 0) lm.scrollToPositionWithOffset(pos, Math.round(fy - (fy - top) * ratio));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w != ow && w > 0) {
            post(new Runnable() {
                @Override
                public void run() {
                    if (getWidth() > 0) applyWidth(panX);
                }
            });
        }
    }

    private void reportPage() {
        if (pageListener == null || doc == null || doc.pageCount == 0) return;
        View v = rv.findChildViewUnder(getWidth() / 2f + panX, getHeight() / 3f);
        int p = v != null ? rv.getChildAdapterPosition(v) : lm.findFirstVisibleItemPosition();
        if (p >= 0) pageListener.onPage(p, doc.pageCount);
    }

    private void disallow(boolean b) {
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(b);
    }

    // ------------------------------------------------------------------ annotations

    @Override
    public void setAnnotationMode(boolean enabled, int color, float width) {
        annotating = enabled;
        penColor = color;
        penWidth = width;
        if (!enabled) cancelActiveStroke();
    }

    private int targetPage() {
        if (lastDrawnPage >= 0) {
            for (int i = 0; i < rv.getChildCount(); i++) {
                View c = rv.getChildAt(i);
                if (c instanceof AnnotatedPageView && ((AnnotatedPageView) c).pageIndex == lastDrawnPage) {
                    return lastDrawnPage;
                }
            }
        }
        if (doc == null || doc.pageCount == 0) return 0;
        View v = rv.findChildViewUnder(getWidth() / 2f + panX, getHeight() / 2f);
        int p = v != null ? rv.getChildAdapterPosition(v) : lm.findFirstVisibleItemPosition();
        return Math.max(0, p);
    }

    private void invalidatePages() {
        for (int i = 0; i < rv.getChildCount(); i++) {
            rv.getChildAt(i).invalidate();
        }
    }

    @Override
    public boolean undoAnnotation() {
        if (docKey == null) return false;
        int p = targetPage();
        if (!AnnotationStore.get(getContext()).undo(docKey, p)) return false;
        invalidatePages();
        return true;
    }

    @Override
    public boolean clearAnnotations() {
        if (docKey == null) return false;
        int p = targetPage();
        if (!AnnotationStore.get(getContext()).clear(docKey, p)) return false;
        cancelActiveStroke();
        invalidatePages();
        return true;
    }

    @Override
    public boolean hasAnnotations() {
        return docKey != null && AnnotationStore.get(getContext()).hasStrokes(docKey, targetPage());
    }

    private void cancelActiveStroke() {
        if (activePageView != null) {
            activePageView.liveStroke = null;
            activePageView.invalidate();
        }
        activePageView = null;
        activeStroke = null;
        drawingStroke = false;
    }

    private void commitActiveStroke() {
        if (activePageView != null && activeStroke != null && !activeStroke.points.isEmpty() && docKey != null && activePageView.pageIndex >= 0) {
            lastDrawnPage = activePageView.pageIndex;
            AnnotationStore.get(getContext()).addStroke(docKey, activePageView.pageIndex, activeStroke);
        }
        cancelActiveStroke();
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (annotating) {
            scaleDetector.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                didPinch = false;
                disallow(true);
            }
            return true;
        }
        scaleDetector.onTouchEvent(e);
        tapDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                didPinch = false;
                if (zoom > 1.01f) disallow(true);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                disallow(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() > 1) return true;
                if (zoom > 1.01f) {
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        boolean horiz = Math.abs(dx) > Math.abs(dy);
                        boolean edge = horiz && ((dx > 0 && panX <= 1f) || (dx < 0 && panX >= maxPan() - 1f));
                        if (edge) {
                            disallow(false); // hand the swipe to the pager: next / previous document
                            return false;
                        }
                        lastX = e.getX();
                        lastY = e.getY();
                        return true;
                    }
                }
                break;
            default:
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (annotating) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) disallow(true);
            scaleDetector.onTouchEvent(e);
            if (e.getPointerCount() >= 2 || scaleDetector.isInProgress()) {
                if (drawingStroke) {
                    if (activeStroke != null && activeStroke.points.size() > 2) commitActiveStroke();
                    else cancelActiveStroke();
                }
                return true;
            }
            switch (action) {
                case MotionEvent.ACTION_DOWN: {
                    View child = rv.findChildViewUnder(e.getX() + panX, e.getY());
                    if (child instanceof AnnotatedPageView) {
                        AnnotatedPageView pv = (AnnotatedPageView) child;
                        if (pv.pageIndex >= 0 && pv.getWidth() > 0 && pv.getHeight() > 0) {
                            float lx = (e.getX() + panX) - pv.getLeft();
                            float ly = e.getY() - pv.getTop();
                            float nx = AnnotationStore.clamp01(lx / pv.getWidth());
                            float ny = AnnotationStore.clamp01(ly / pv.getHeight());
                            activePageView = pv;
                            activeStroke = new AnnotationStore.Stroke(penColor, penWidth);
                            activeStroke.points.add(new float[]{nx, ny});
                            pv.liveStroke = activeStroke;
                            drawingStroke = true;
                            lastAnnX = e.getX();
                            lastAnnY = e.getY();
                            pv.invalidate();
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE:
                    if (drawingStroke && activePageView != null && activeStroke != null
                            && activePageView.getWidth() > 0 && activePageView.getHeight() > 0) {
                        float dx = e.getX() - lastAnnX, dy = e.getY() - lastAnnY;
                        if (dx * dx + dy * dy >= 4f) {
                            float lx = (e.getX() + panX) - activePageView.getLeft();
                            float ly = e.getY() - activePageView.getTop();
                            float nx = AnnotationStore.clamp01(lx / activePageView.getWidth());
                            float ny = AnnotationStore.clamp01(ly / activePageView.getHeight());
                            activeStroke.points.add(new float[]{nx, ny});
                            lastAnnX = e.getX();
                            lastAnnY = e.getY();
                            activePageView.invalidate();
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (drawingStroke && activePageView != null && activeStroke != null) {
                        if (activePageView.getWidth() > 0 && activePageView.getHeight() > 0) {
                            float lx = (e.getX() + panX) - activePageView.getLeft();
                            float ly = e.getY() - activePageView.getTop();
                            float nx = AnnotationStore.clamp01(lx / activePageView.getWidth());
                            float ny = AnnotationStore.clamp01(ly / activePageView.getHeight());
                            float[] last = activeStroke.points.get(activeStroke.points.size() - 1);
                            if (Math.abs(last[0] - nx) > 1e-4f || Math.abs(last[1] - ny) > 1e-4f) {
                                activeStroke.points.add(new float[]{nx, ny});
                            }
                        }
                        commitActiveStroke();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    cancelActiveStroke();
                    break;
                default:
                    break;
            }
            return true;
        }
        scaleDetector.onTouchEvent(e);
        tapDetector.onTouchEvent(e);
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = e.getX();
                lastY = e.getY();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP: {
                int idx = e.getActionIndex() == 0 ? 1 : 0;
                if (idx < e.getPointerCount()) {
                    lastX = e.getX(idx);
                    lastY = e.getY(idx);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (scaleDetector.isInProgress() || e.getPointerCount() > 1) break;
                float dx = e.getX() - lastX, dy = e.getY() - lastY;
                lastX = e.getX();
                lastY = e.getY();
                if (zoom > 1.01f) {
                    panX = Math.max(0f, Math.min(maxPan(), panX - dx));
                    rv.setTranslationX(-panX);
                    rv.scrollBy(0, Math.round(-dy));
                }
                break;
            case MotionEvent.ACTION_UP:
                if (zoom > 1.01f && !didPinch) {
                    vt.computeCurrentVelocity(1000);
                    rv.fling(0, Math.round(-vt.getYVelocity()));
                }
                recycleVt();
                break;
            case MotionEvent.ACTION_CANCEL:
                recycleVt();
                break;
            default:
                break;
        }
        return true;
    }

    private void recycleVt() {
        if (vt != null) {
            vt.recycle();
            vt = null;
        }
    }

    // ------------------------------------------------------------------ pages

    private int pageWidth() {
        int w = Math.round(getWidth() * zoom);
        return w > 0 ? w : getResources().getDisplayMetrics().widthPixels;
    }

    private static final class AnnotatedPageView extends ImageView {
        final Paint annPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path annPath = new Path();
        final float[] ptBuf = new float[2];
        String docKey;
        int pageIndex = -1;
        AnnotationStore.Stroke liveStroke;

        AnnotatedPageView(Context c) {
            super(c);
            setScaleType(ScaleType.FIT_XY);
            setBackgroundColor(Color.WHITE);
            annPaint.setStrokeCap(Paint.Cap.ROUND);
            annPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (docKey == null || pageIndex < 0) return;
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            List<AnnotationStore.Stroke> list = AnnotationStore.get(getContext()).getStrokes(docKey, pageIndex);
            for (int i = 0; i < list.size(); i++) {
                AnnotationStore.drawStroke(canvas, list.get(i), w, h, null, 1f, annPaint, annPath, ptBuf);
            }
            if (liveStroke != null) {
                AnnotationStore.drawStroke(canvas, liveStroke, w, h, null, 1f, annPaint, annPath, ptBuf);
            }
        }
    }

    private static final class PageVH extends RecyclerView.ViewHolder {
        final AnnotatedPageView iv;
        volatile int page = -1;

        PageVH(AnnotatedPageView v) {
            super(v);
            iv = v;
        }
    }

    private final class PagesAdapter extends RecyclerView.Adapter<PageVH> {
        @NonNull
        @Override
        public PageVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new PageVH(new AnnotatedPageView(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(@NonNull final PageVH h, final int pos) {
            h.page = pos;
            h.iv.docKey = docKey;
            h.iv.pageIndex = pos;
            h.iv.liveStroke = (activePageView == h.iv) ? activeStroke : null;
            final int w = pageWidth();
            float ratio = pos < ratios.length ? ratios[pos] : 1.414f;
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(w, Math.max(1, Math.round(w * ratio)));
            lp.bottomMargin = gap;
            h.itemView.setLayoutParams(lp);

            final int rw = Math.min(w, MAX_RENDER_WIDTH);
            final String key = pos + "@" + rw;
            final LruCache<String, Bitmap> c = cache;
            if (c == null) return;
            Bitmap exact = c.get(key);
            if (exact != null) {
                h.iv.setImageBitmap(exact);
                return;
            }
            h.iv.setImageBitmap(anyCached(c, pos)); // blurry placeholder while the sharp one renders
            final int gen = generation;
            final PdfDoc d = doc;
            final ExecutorService exec = ex;
            if (d == null || exec == null) return;
            try {
                exec.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != generation || h.page != pos || rw != Math.min(pageWidth(), MAX_RENDER_WIDTH)) return;
                        final Bitmap b = d.render(pos, rw);
                        if (b == null) return;
                        c.put(key, b);
                        post(new Runnable() {
                            @Override
                            public void run() {
                                if (gen != generation) return;
                                if (h.page == pos) h.iv.setImageBitmap(b);
                                float r = (float) b.getHeight() / b.getWidth();
                                if (pos < ratios.length && Math.abs(r - ratios[pos]) > 0.01f) {
                                    ratios[pos] = r;
                                    notifyItemChanged(pos);
                                }
                            }
                        });
                    }
                });
            } catch (Exception ignored) {
            }
        }

        @Override
        public void onViewRecycled(@NonNull PageVH h) {
            h.page = -1;
            h.iv.docKey = null;
            h.iv.pageIndex = -1;
            h.iv.liveStroke = null;
            h.iv.setImageDrawable(null);
        }

        @Override
        public int getItemCount() {
            return ratios.length;
        }
    }

    private static Bitmap anyCached(LruCache<String, Bitmap> c, int pos) {
        String prefix = pos + "@";
        Bitmap best = null;
        for (Map.Entry<String, Bitmap> e : c.snapshot().entrySet()) {
            if (e.getKey().startsWith(prefix) && (best == null || e.getValue().getWidth() > best.getWidth())) {
                best = e.getValue();
            }
        }
        return best;
    }
}
