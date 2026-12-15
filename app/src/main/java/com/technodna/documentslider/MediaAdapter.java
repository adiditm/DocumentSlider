package com.technodna.documentslider;

import android.view.LayoutInflater;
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
    }

    public List<MediaItem> items;
    public final Set<String> selected = new HashSet<>();
    public boolean selectMode;
    public boolean showNumbers;
    private final Listener listener;
    private final int thumbSize;

    public MediaAdapter(List<MediaItem> items, int thumbSize, Listener l) {
        this.items = items;
        this.thumbSize = thumbSize;
        this.listener = l;
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView thumb;
        final TextView name, badge, num, check;
        final View dim;

        VH(View v) {
            super(v);
            thumb = v.findViewById(R.id.thumb);
            name = v.findViewById(R.id.name);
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
        h.badge.setVisibility(it.pdf || it.doc ? View.VISIBLE : View.GONE);
        h.badge.setText(it.pdf ? "PDF" : "DOC");
        h.badge.setBackgroundResource(it.pdf ? R.drawable.bg_badge : R.drawable.bg_badge_doc);
        h.num.setVisibility(showNumbers ? View.VISIBLE : View.GONE);
        h.num.setText(String.valueOf(position + 1));
        boolean sel = selected.contains(it.uri);
        h.check.setVisibility(sel ? View.VISIBLE : View.GONE);
        h.dim.setVisibility(sel ? View.VISIBLE : View.GONE);
        ThumbLoader.get(h.itemView.getContext()).load(it, h.thumb, thumbSize);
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

    @Override
    public int getItemCount() {
        return items.size();
    }
}
