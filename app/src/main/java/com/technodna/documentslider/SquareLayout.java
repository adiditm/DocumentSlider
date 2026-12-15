package com.technodna.documentslider;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/** FrameLayout whose height always equals its width. */
public class SquareLayout extends FrameLayout {
    public SquareLayout(Context c) {
        super(c);
    }

    public SquareLayout(Context c, AttributeSet a) {
        super(c, a);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, widthSpec);
        int w = getMeasuredWidth();
        setMeasuredDimension(w, w);
    }
}
