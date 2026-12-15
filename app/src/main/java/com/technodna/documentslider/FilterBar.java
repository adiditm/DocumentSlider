package com.technodna.documentslider;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/** Row of "Gambar / PDF / Dokumen" toggles. The chosen filter is remembered between screens. */
public class FilterBar extends LinearLayout {
    public interface OnChange {
        void onFilterChanged(int mask);
    }

    private static final String PREFS = "filters";
    private static final String KEY = "mask";

    private int mask;
    private final OnChange listener;

    public FilterBar(final Context c, OnChange l) {
        super(c);
        listener = l;
        mask = savedMask(c);
        setOrientation(HORIZONTAL);
        setBackgroundColor(Color.WHITE);
        float d = c.getResources().getDisplayMetrics().density;
        setPadding((int) (8 * d), (int) (2 * d), (int) (8 * d), (int) (2 * d));
        add(c, "Gambar", MediaItem.KIND_IMAGE);
        add(c, "PDF", MediaItem.KIND_PDF);
        add(c, "Dokumen (Word)", MediaItem.KIND_DOC);
    }

    private void add(final Context c, String label, final int bit) {
        CheckBox cb = new CheckBox(c);
        cb.setText(label);
        cb.setChecked((mask & bit) != 0);
        cb.setTextSize(14);
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        addView(cb, lp);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                mask = on ? (mask | bit) : (mask & ~bit);
                c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, mask).apply();
                listener.onFilterChanged(mask);
            }
        });
    }

    public int mask() {
        return mask;
    }

    public static int savedMask(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.getInt(KEY, MediaItem.KIND_ALL);
    }

    public static List<MediaItem> apply(List<MediaItem> in, int mask) {
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : in) if ((m.kind & mask) != 0) out.add(m);
        return out;
    }
}
