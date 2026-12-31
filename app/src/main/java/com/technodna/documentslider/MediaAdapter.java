package com.technodna.documentslider;

import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Thumbnail grid adapter shared by the folder/album grid and the media picker. */
public class MediaAdapter extends RecyclerView.Adapter<MediaAdapter.VH> {
    public interface Listener {
        void onClick(int position);

        void onLongClick(int position);

        void onDoubleTap(int position);
    }

    public List<MediaItem> items;
    public final Set<String> selected = new HashSet<>();
    public boolean selectMode;
    public boolean showNumbers;
    public boolean enableDoubleTap;
    private final Listener listener;
    private final int thumbSize;

    public MediaAdapter(List<MediaItem> items, int thumbSize, Listener l) {
        this.items = items;
        this.thumbSize = thumbSize;
        this.listener = l;
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView thumb;
        final TextView name, mark, badge, num, check;
        final View dim;

        VH(View v) {
            super(v);
            thumb = v.findViewById(R.id.thumb);
            name = v.findViewById(R.id.name);
            mark = v.findViewById(R.id.mark);
            badge = v.findViewById(R.id.badge);
            num = v.findViewById(R.id.num);
            check = v.findViewById(R.id.check);
            dim = v.findViewById(R.id.dim);
        }
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_media, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull final VH h, int position) {
        MediaItem it = items.get(position);
        h.name.setText(it.name);
        if (it.mark.isEmpty()) {
            h.mark.setVisibility(View.GONE);
        } else {
            h.mark.setText(it.mark);
            h.mark.setVisibility(View.VISIBLE);
        }
        h.badge.setVisibility(it.pdf || it.doc ? View.VISIBLE : View.GONE);
        h.badge.setText(it.pdf ? "PDF" : "DOC");
        h.badge.setBackgroundResource(it.pdf ? R.drawable.bg_badge : R.drawable.bg_badge_doc);
        h.num.setVisibility(showNumbers ? View.VISIBLE : View.GONE);
        h.num.setText(String.valueOf(position + 1));
        boolean sel = selected.contains(it.uri);
        h.check.setVisibility(sel ? View.VISIBLE : View.GONE);
        h.dim.setVisibility(sel ? View.VISIBLE : View.GONE);
        ThumbLoader.get(h.itemView.getContext()).load(it, h.thumb, thumbSize);
        if (enableDoubleTap) {
            h.itemView.setOnClickListener(null);
            h.itemView.setOnLongClickListener(null);
            final GestureDetector gd = new GestureDetector(h.itemView.getContext(),
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onDown(MotionEvent e) {
                            return true;
                        }

                        @Override
                        public boolean onSingleTapConfirmed(MotionEvent e) {
                            int p = h.getAdapterPosition();
                            if (p != RecyclerView.NO_POSITION) listener.onClick(p);
                            return true;
                        }

                        @Override
                        public boolean onDoubleTap(MotionEvent e) {
                            int p = h.getAdapterPosition();
                            if (p != RecyclerView.NO_POSITION) listener.onDoubleTap(p);
                            return true;
                        }

                        @Override
                        public void onLongPress(MotionEvent e) {
                            int p = h.getAdapterPosition();
                            if (p != RecyclerView.NO_POSITION) listener.onLongClick(p);
                        }
                    });
            h.itemView.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    return gd.onTouchEvent(event);
                }
            });
        } else {
            h.itemView.setOnTouchListener(null);
            h.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int p = h.getAdapterPosition();
                    if (p != RecyclerView.NO_POSITION) listener.onClick(p);
                }
            });
            h.itemView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    int p = h.getAdapterPosition();
                    if (p != RecyclerView.NO_POSITION) listener.onLongClick(p);
                    return true;
                }
            });
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }
}
