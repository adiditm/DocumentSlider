package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/** Compact reusable search bar with magnifying-glass icon, clear button, and token matching. */
public class SearchBox extends LinearLayout {
    public interface OnChange {
        void onQueryChanged(String query);
    }

    private final EditText input;
    private final TextView clearBtn;
    private final OnChange listener;
    private boolean suppress;

    public SearchBox(final Context c, String hint, OnChange l) {
        super(c);
        this.listener = l;
        float d = c.getResources().getDisplayMetrics().density;

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(Color.WHITE);
        setPadding((int) (10 * d), (int) (6 * d), (int) (10 * d), (int) (6 * d));

        // Container pill inside outer white strip
        LinearLayout pill = new LinearLayout(c);
        pill.setOrientation(HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding((int) (10 * d), (int) (2 * d), (int) (6 * d), (int) (2 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF1F5F9);
        bg.setCornerRadius(10 * d);
        bg.setStroke(Math.max(1, Math.round(d)), 0xFFCBD5E1);
        UiStyle.setBg(pill, bg);

        ImageView icon = new ImageView(c);
        icon.setImageDrawable(UiStyle.tintedIcon(c, R.drawable.ic_file_search, 0xFF64748B, 18));
        LayoutParams ilp = new LayoutParams((int) (18 * d), (int) (18 * d));
        ilp.rightMargin = (int) (8 * d);
        pill.addView(icon, ilp);

        input = new EditText(c);
        input.setHint(hint);
        input.setHintTextColor(0xFF94A3B8);
        input.setTextColor(0xFF1E293B);
        input.setTextSize(14);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        pill.addView(input, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearBtn = new TextView(c);
        clearBtn.setText("✕");
        clearBtn.setTextColor(0xFF64748B);
        clearBtn.setTextSize(14);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setPadding((int) (8 * d), (int) (4 * d), (int) (8 * d), (int) (4 * d));
        clearBtn.setVisibility(GONE);
        clearBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                input.setText("");
                input.clearFocus();
                hideKeyboard(c);
            }
        });
        pill.addView(clearBtn);

        addView(pill, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String q = s.toString();
                clearBtn.setVisibility(q.isEmpty() ? GONE : VISIBLE);
                if (!suppress && listener != null) listener.onQueryChanged(query());
            }
        });

        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    hideKeyboard(c);
                    input.clearFocus();
                    return true;
                }
                return false;
            }
        });
    }

    public String rawText() {
        return input.getText().toString().trim();
    }

    public String query() {
        return rawText().toLowerCase(Locale.ROOT);
    }

    public void clear(boolean notify) {
        if (input.getText().length() == 0) return;
        suppress = !notify;
        input.setText("");
        suppress = false;
    }

    public static boolean matches(String text, String lowerQuery) {
        if (lowerQuery == null || lowerQuery.isEmpty()) return true;
        if (text == null || text.isEmpty()) return false;
        String hay = text.toLowerCase(Locale.ROOT);
        int start = 0, n = lowerQuery.length();
        while (start < n) {
            while (start < n && lowerQuery.charAt(start) <= ' ') start++;
            if (start >= n) break;
            int end = start;
            while (end < n && lowerQuery.charAt(end) > ' ') end++;
            if (!hay.contains(lowerQuery.substring(start, end))) return false;
            start = end;
        }
        return true;
    }

    private void hideKeyboard(Context c) {
        try {
            InputMethodManager imm = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }
}
