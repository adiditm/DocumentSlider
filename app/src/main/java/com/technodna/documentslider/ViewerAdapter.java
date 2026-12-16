package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.DisplayMetrics;
import android.util.SparseArray;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** One page of the ViewPager2 = one image, one Word file, one PDF (scroll mode) or one PDF page (slide mode). */
public class ViewerAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public interface PdfPageCallback {
        void onPdfPage(int itemPosition, int page, int count);
    }

    private static final int T_IMAGE = 0, T_PDF = 1, T_DOC = 2;

    private final Context ctx;
    private final List<Slide> slides;
    private final Runnable tap;
    private final PdfPageCallback pdfCb;
    private final int maxSide;
    private final int pageEdge;
    private final SparseArray<AnnotatableView> bound = new SparseArray<>();
    private boolean annotating;
    private int penColor = 0xFFE53935;
    private float penWidth = 0.007f;

    public ViewerAdapter(Context ctx, List<Slide> slides, Runnable tap, PdfPageCallback cb) {
        this.ctx = ctx;
        this.slides = slides;
        this.tap = tap;
        this.pdfCb = cb;
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int longest = Math.max(dm.widthPixels, dm.heightPixels);
        this.maxSide = Math.min(3072, longest * 2);
        this.pageEdge = Math.min(PdfDoc.MAX_EDGE, longest * 2); // slide-mode page bitmap, long edge
    }

    @Override
    public int getItemViewType(int position) {
        Slide s = slides.get(position);
        if (s.page >= 0) return T_IMAGE; // a single PDF page is shown like an image (pinch zoom, pan)
        MediaItem m = s.item;
        return m.pdf ? T_PDF : m.doc ? T_DOC : T_IMAGE;
    }

    @Override
    public int getItemCount() {
        return slides.size();
    }

    private static final class ImgVH extends RecyclerView.ViewHolder {
        final ZoomImageView view;
        int token;

        ImgVH(ZoomImageView v) {
            super(v);
            view = v;
        }
    }

    private static final class PdfVH extends RecyclerView.ViewHolder {
        final PdfZoomLayout view;

        PdfVH(PdfZoomLayout v) {
            super(v);
            view = v;
        }
    }

    private static final class DocVH extends RecyclerView.ViewHolder {
        final DocWebView view;

        DocVH(DocWebView v) {
            super(v);
            view = v;
        }
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        ViewGroup.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (type == T_PDF) {
            final PdfVH[] holder = new PdfVH[1];
            PdfZoomLayout p = new PdfZoomLayout(ctx);
            p.setLayoutParams(lp);
            p.setTapListener(tap);
            p.setPageListener(new PdfZoomLayout.PageListener() {
                @Override
                public void onPage(int page, int count) {
                    int pos = holder[0].getAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION && pdfCb != null) pdfCb.onPdfPage(pos, page, count);
                }
            });
            holder[0] = new PdfVH(p);
            return holder[0];
        }
        if (type == T_DOC) {
            DocWebView w = new DocWebView(ctx);
            w.setLayoutParams(lp);
            w.setTapListener(tap);
            return new DocVH(w);
        }
        ZoomImageView z = new ZoomImageView(ctx);
        z.setLayoutParams(lp);
        z.setTapListener(tap);
        return new ImgVH(z);
    }

    public void setAnnotationState(boolean on, int color, float width) {
        annotating = on;
        penColor = color;
        penWidth = width;
        for (int i = 0; i < bound.size(); i++) {
            bound.valueAt(i).setAnnotationMode(on, color, width);
        }
    }

    public boolean undoAt(int pos) {
        AnnotatableView v = bound.get(pos);
        return v != null && v.undoAnnotation();
    }

    public boolean clearAt(int pos) {
        AnnotatableView v = bound.get(pos);
        return v != null && v.clearAnnotations();
    }

    public boolean hasAnnotationsAt(int pos) {
        AnnotatableView v = bound.get(pos);
        return v != null && v.hasAnnotations();
    }

    private void track(int position, AnnotatableView av) {
        for (int i = bound.size() - 1; i >= 0; i--) {
            if (bound.valueAt(i) == av) bound.removeAt(i);
        }
        bound.put(position, av);
        av.setAnnotationMode(annotating, penColor, penWidth);
    }

    private void untrack(AnnotatableView av) {
        for (int i = bound.size() - 1; i >= 0; i--) {
            if (bound.valueAt(i) == av) bound.removeAt(i);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int position) {
        final Slide s = slides.get(position);
        final MediaItem it = s.item;
        if (h instanceof PdfVH) {
            PdfZoomLayout p = ((PdfVH) h).view;
            p.setStartPage(s.hint);
            s.hint = 0;
            p.open(it.uriObj());
            track(position, p);
            return;
        }
        if (h instanceof DocVH) {
            DocWebView w = ((DocVH) h).view;
            w.open(it);
            track(position, w);
            return;
        }
        final ImgVH vh = (ImgVH) h;
        vh.view.setImageDrawable(null);
        vh.view.bindAnnotation(it.uri, s.page >= 0 ? s.page : 0);
        track(position, vh.view);
        final int my = ++vh.token;
        if (s.page >= 0) { // one page of a PDF (slide mode)
            Bg.IO.execute(new Runnable() {
                @Override
                public void run() {
                    if (vh.token != my) return;
                    final Bitmap b = PdfDoc.renderCached(ctx, it.uriObj(), s.page, pageEdge);
                    Bg.UI.post(new Runnable() {
                        @Override
                        public void run() {
                            if (vh.token != my) return;
                            if (b != null) {
                                vh.view.setImageBitmap(b);
                            } else {
                                Toast.makeText(ctx,
                                        Lang.t(ctx, "Cannot open page " + (s.page + 1) + " of " + it.name,
                                                "Tidak bisa membuka halaman " + (s.page + 1) + " dari " + it.name),
                                        Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                }
            });
            return;
        }
        Bg.IO.execute(new Runnable() {
            @Override
            public void run() {
                if (vh.token != my) return;
                final Bitmap b = ThumbLoader.decode(ctx, it.uriObj(), maxSide, false);
                Bg.UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (vh.token != my) return;
                        if (b != null) {
                            vh.view.setImageBitmap(b);
                        } else {
                            Toast.makeText(ctx,
                                    Lang.t(ctx, "Cannot open " + it.name, "Tidak bisa membuka " + it.name),
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    @Override
    public void onViewRecycled(@NonNull RecyclerView.ViewHolder h) {
        if (h instanceof PdfVH) {
            PdfZoomLayout p = ((PdfVH) h).view;
            untrack(p);
            p.release();
        } else if (h instanceof DocVH) {
            DocWebView w = ((DocVH) h).view;
            untrack(w);
            w.release();
        } else if (h instanceof ImgVH) {
            ImgVH vh = (ImgVH) h;
            vh.token++;
            untrack(vh.view);
            vh.view.clearBinding();
            vh.view.setImageDrawable(null);
        }
    }
}
