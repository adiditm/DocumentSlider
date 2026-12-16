package com.technodna.documentslider;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

import androidx.core.widget.CompoundButtonCompat;

import java.util.ArrayList;
import java.util.List;

/** Row of colour-coded "Gambar / PDF / Dokumen" toggles. The chosen filter is remembered between screens. */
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
        setPadding((int) (8 * d), (int) (6 * d), (int) (8 * d), (int) (6 * d));
        add(c, Lang.t(c, "Images", "Gambar"), MediaItem.KIND_IMAGE, UiStyle.PRIMARY, UiStyle.TEAL_SOFT);
        add(c, "PDF", MediaItem.KIND_PDF, 0xFFD9534F, UiStyle.DANGER_SOFT);
        add(c, Lang.t(c, "Documents", "Dokumen"), MediaItem.KIND_DOC, UiStyle.BLUE, UiStyle.BLUE_SOFT);
    }

    private void add(final Context c, String label, final int bit, int fgColor, int chipBg) {
        float d = c.getResources().getDisplayMetrics().density;
        CheckBox cb = new CheckBox(c);
        cb.setText(label);
        cb.setChecked((mask & bit) != 0);
        cb.setTextSize(13);
        cb.setTextColor(fgColor);
        cb.setTypeface(cb.getTypeface(), android.graphics.Typeface.BOLD);
        CompoundButtonCompat.setButtonTintList(cb, ColorStateList.valueOf(fgColor));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(chipBg);
        bg.setCornerRadius(14 * d);
        UiStyle.setBg(cb, bg);
        cb.setPadding((int) (4 * d), (int) (4 * d), (int) (10 * d), (int) (4 * d));
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        int m = (int) (3 * d);
        lp.setMargins(m, 0, m, 0);
        addView(cb, lp);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                mask = on ? (mask | bit) : (mask & ~bit);
                c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, mask).apply();
                AppBackup.syncSettingsAsync(c);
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
