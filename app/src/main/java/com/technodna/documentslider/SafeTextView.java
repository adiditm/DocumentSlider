package com.technodna.documentslider;

import android.content.Context;
import android.os.Build;
import android.text.TextUtils;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatTextView;

/**
 * TextView that guards against the Android 4.x (API 14-19) StaticLayout.calculateEllipsis
 * ArrayIndexOutOfBoundsException when ellipsizing long or hyphenated filenames.
 */
public class SafeTextView extends AppCompatTextView {
    public SafeTextView(Context context) {
        super(context);
    }

    public SafeTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public SafeTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        try {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        } catch (IndexOutOfBoundsException e) {
            if (Build.VERSION.SDK_INT < 21 && getEllipsize() != TextUtils.TruncateAt.END) {
                setEllipsize(TextUtils.TruncateAt.END);
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            } else {
                throw e;
            }
        }
    }
}
