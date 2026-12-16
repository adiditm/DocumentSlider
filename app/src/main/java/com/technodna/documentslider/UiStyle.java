package com.technodna.documentslider;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.StateSet;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.drawable.DrawableCompat;

/** Shared semantic colours, tinted vector icon helpers, and styled pill buttons for Android UI. */
public final class UiStyle {
    public static final int PRIMARY = 0xFF00796B;
    public static final int PRIMARY_DARK = 0xFF004D40;
    public static final int TEAL_SOFT = 0xFFE0F2F1;
    public static final int BLUE = 0xFF1E6FD9;
    public static final int BLUE_SOFT = 0xFFE8F1FC;
    public static final int AMBER = 0xFFD97706;
    public static final int AMBER_DARK = 0xFFB45309;
    public static final int AMBER_SOFT = 0xFFFEF3C7;
    public static final int PURPLE = 0xFF7C3AED;
    public static final int PURPLE_SOFT = 0xFFF3E8FF;
    public static final int EMERALD = 0xFF059669;
    public static final int EMERALD_SOFT = 0xFFE6F7F1;
    public static final int DANGER = 0xFFDC2626;
    public static final int DANGER_SOFT = 0xFFFEE2E2;
    public static final int NEUTRAL_SOFT = 0xFFEDF1F5;
    public static final int NEUTRAL_FG = 0xFF334155;
    public static final int BORDER_LIGHT = 0xFFD9E2EC;

    private UiStyle() {
    }

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    @SuppressWarnings("deprecation")
    public static void setBg(View v, Drawable d) {
        if (Build.VERSION.SDK_INT >= 16) v.setBackground(d);
        else v.setBackgroundDrawable(d);
    }

    public static Drawable tintedIcon(Context c, int resId, int color, int sizeDp) {
        Drawable raw = AppCompatResources.getDrawable(c, resId);
        if (raw == null) return null;
        Drawable d = DrawableCompat.wrap(raw.mutate());
        DrawableCompat.setTint(d, color);
        int px = dp(c, sizeDp);
        d.setBounds(0, 0, px, px);
        return d;
    }

    public static StateListDrawable pillBg(Context c, int bgColor, int strokeColor, int radiusDp) {
        float r = dp(c, radiusDp);
        int strokeW = strokeColor != 0 ? Math.max(1, dp(c, 1)) : 0;

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(bgColor);
        normal.setCornerRadius(r);
        if (strokeW > 0) normal.setStroke(strokeW, strokeColor);

        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(darken(bgColor, 0.88f));
        pressed.setCornerRadius(r);
        if (strokeW > 0) pressed.setStroke(strokeW, strokeColor);

        GradientDrawable disabled = new GradientDrawable();
        disabled.setColor(0xFFE2E8F0);
        disabled.setCornerRadius(r);

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        sld.addState(new int[]{android.R.attr.state_pressed}, pressed);
        sld.addState(StateSet.WILD_CARD, normal);
        return sld;
    }

    public static Button styledBtn(Context c, String text, int iconRes, int bgColor, int fgColor, int strokeColor) {
        Button b = new Button(c);
        b.setAllCaps(false);
        b.setTextSize(13.5f);
        b.setTextColor(fgColor);
        setBg(b, pillBg(c, bgColor, strokeColor, 10));
        b.setPadding(dp(c, 12), dp(c, 8), dp(c, 14), dp(c, 8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        setBtnContent(c, b, text, iconRes, fgColor, 17);
        return b;
    }

    public static void setBtnContent(Context c, TextView tv, String text, int iconRes, int fgColor, int iconDp) {
        tv.setText(text);
        tv.setCompoundDrawablePadding(dp(c, 6));
        Drawable d = iconRes != 0 ? tintedIcon(c, iconRes, fgColor, iconDp) : null;
        tv.setCompoundDrawables(d, null, null, null);
    }

    public static View iconBadge(Context c, int iconRes, int bgColor, int fgColor, int boxDp, int iconDp) {
        FrameLayout box = new FrameLayout(c);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(c, 12));
        setBg(box, gd);
        ImageView iv = new ImageView(c);
        iv.setImageDrawable(tintedIcon(c, iconRes, fgColor, iconDp));
        int sz = dp(c, iconDp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
        box.addView(iv, lp);
        int bsz = dp(c, boxDp);
        box.setLayoutParams(new android.widget.LinearLayout.LayoutParams(bsz, bsz));
        return box;
    }

    private static int darken(int color, float factor) {
        int a = (color >>> 24) & 0xFF;
        int r = Math.round(((color >>> 16) & 0xFF) * factor);
        int g = Math.round(((color >>> 8) & 0xFF) * factor);
        int b = Math.round((color & 0xFF) * factor);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
