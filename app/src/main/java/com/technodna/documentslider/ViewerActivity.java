package com.technodna.documentslider;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Full-window viewer. Swipe left/right to move through the list (folder order or album order).
 * PDFs are shown either as one scrolling document ("Scroll") or one slide per page ("Slide"); the button at the
 * top right switches, and the choice is remembered.
 */
public class ViewerActivity extends AppCompatActivity {
    public static final String EXTRA_START = "start";
    private static final String PREFS = "viewer", KEY_SLIDE = "pdfSlide", KEY_COLOR = "annColor", KEY_WIDTH = "annWidth";
    private static final int[] PALETTE = {
            0xFFE53935, 0xFF1E88E5, 0xFF43A047, 0xFFFDD835,
            0xFFFB8C00, 0xFF8E24AA, 0xFF111111, 0xFFFFFFFF
    };
    private static final float[] WIDTHS = {0.0035f, 0.007f, 0.014f};
    private static final String[] WIDTH_LABELS_EN = {"Thin", "Medium", "Thick"};
    private static final String[] WIDTH_LABELS_ID = {"Tipis", "Sedang", "Tebal"};

    /** Page counts of PDFs, so switching modes again does not reopen every file. */
    private static final Map<String, Integer> PAGE_COUNTS = new HashMap<>();

    private List<MediaItem> items;
    private List<Slide> slides = new ArrayList<>();
    private ViewPager2 pager;
    private ViewerAdapter adapter;
    private TextView top, bottom, modeBtn, rotateBtn, annotateBtn, busy;
    private ImageView customColorBtn;
    private LinearLayout annotateBar;
    private final List<View> swatchViews = new ArrayList<>();
    private final List<TextView> widthBtns = new ArrayList<>();
    private boolean chrome = true, slideMode, hasPdf, annotating;
    private int penColor = PALETTE[0];
    private float penWidth = WIDTHS[1];
    private float density;
    private int buildToken;
    private final int[] pdfPage = {-1, 0};
    private final Runnable autoHide = new Runnable() {
        @Override
        public void run() {
            if (!annotating) setChrome(false);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int start = getIntent().getIntExtra(EXTRA_START, 0);
        items = new ArrayList<>(Session.items);

        // Opened from another app / file manager (ACTION_VIEW)?
        Uri data = getIntent().getData();
        if (Intent.ACTION_VIEW.equals(getIntent().getAction()) && data != null) {
            items = new ArrayList<>();
            start = buildFromViewIntent(data);
        }
        if (items.isEmpty()) {
            Toast.makeText(this, Lang.t(this, "Nothing to display", "Tidak ada yang bisa ditampilkan"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        start = Math.max(0, Math.min(items.size() - 1, start));
        AppBackup.restoreOrInit(this);
        for (MediaItem m : items) hasPdf |= m.pdf;
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        slideMode = hasPdf && sp.getBoolean(KEY_SLIDE, false);
        penColor = sp.getInt(KEY_COLOR, PALETTE[0]);
        penWidth = sp.getFloat(KEY_WIDTH, WIDTHS[1]);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        pager = new ViewPager2(this);
        pager.setOffscreenPageLimit(1);
        root.addView(pager, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        float d = getResources().getDisplayMetrics().density;
        density = d;
        top = overlay(d);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tlp.topMargin = (int) (12 * d);
        root.addView(top, tlp);

        LinearLayout topActions = new LinearLayout(this);
        topActions.setOrientation(LinearLayout.HORIZONTAL);
        topActions.setGravity(Gravity.CENTER_VERTICAL);

        rotateBtn = overlay(d);
        rotateBtn.setGravity(Gravity.CENTER_VERTICAL);
        UiStyle.setBtnContent(this, rotateBtn, Lang.t(this, "Rotate", "Putar"), R.drawable.ic_rotate, Color.WHITE, 16);
        rotateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rotateCurrent();
            }
        });
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.rightMargin = (int) (8 * d);
        topActions.addView(rotateBtn, rbLp);

        annotateBtn = overlay(d);
        annotateBtn.setGravity(Gravity.CENTER_VERTICAL);
        UiStyle.setBtnContent(this, annotateBtn, Lang.t(this, "Annotate", "Anotasi"), R.drawable.ic_edit, Color.WHITE, 16);
        annotateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAnnotating(!annotating);
            }
        });
        topActions.addView(annotateBtn);

        modeBtn = overlay(d);
        modeBtn.setGravity(Gravity.CENTER_VERTICAL);
        modeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleMode();
            }
        });
        LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mbLp.leftMargin = (int) (8 * d);
        topActions.addView(modeBtn, mbLp);

        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        mlp.topMargin = (int) (56 * d);
        mlp.rightMargin = (int) (12 * d);
        root.addView(topActions, mlp);

        bottom = overlay(d);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = (int) (16 * d);
        root.addView(bottom, blp);

        annotateBar = buildAnnotateBar(d);
        annotateBar.setVisibility(View.GONE);
        root.addView(annotateBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        busy = overlay(d);
        busy.setText(Lang.t(this, "Preparing PDF pages…", "Menyiapkan halaman PDF…"));
        busy.setVisibility(View.GONE);
        root.addView(busy, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        setContentView(root);

        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                pdfPage[0] = -1;
                updateTop();
                updateBottom();
            }
        });
        applySlides(start, 0);
        top.postDelayed(autoHide, 2500);
    }

    @Override
    protected void onDestroy() {
        buildToken++;
        Bg.IO.execute(new Runnable() {
            @Override
            public void run() {
                PdfDoc.releaseCache();
            }
        });
        super.onDestroy();
    }

    private TextView overlay(float d) {
        TextView t = new TextView(this);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setBackgroundResource(R.drawable.bg_overlay);
        t.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        return t;
    }

    // ------------------------------------------------------------------ slides

    /** Builds the page list for the current mode and shows the given page of the given document. */
    private void applySlides(final int docIndex, final int page) {
        final int token = ++buildToken;
        if (!slideMode) {
            install(plainSlides(), docIndex, page);
            return;
        }
        busy.setVisibility(View.VISIBLE);
        Bg.IO.execute(new Runnable() {
            @Override
            public void run() {
                final List<Slide> list = flatten();
                Bg.UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != buildToken || isFinishing()) return;
                        busy.setVisibility(View.GONE);
                        install(list, docIndex, page);
                    }
                });
            }
        });
    }

    private List<Slide> plainSlides() {
        List<Slide> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) out.add(new Slide(items.get(i), i, -1, 0));
        return out;
    }

    /** One slide per PDF page (other files stay one slide each). Runs on a background thread. */
    private List<Slide> flatten() {
        List<Slide> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            MediaItem m = items.get(i);
            if (m.pdf) {
                int n = pageCount(m);
                if (n > 0) {
                    for (int p = 0; p < n; p++) out.add(new Slide(m, i, p, n));
                    continue;
                }
            }
            out.add(new Slide(m, i, -1, 0)); // unreadable PDF: shown as a whole so the error message appears
        }
        return out;
    }

    private int pageCount(MediaItem m) {
        synchronized (PAGE_COUNTS) {
            Integer c = PAGE_COUNTS.get(m.uri);
            if (c != null) return c;
        }
        int n = PdfDoc.pageCountOf(this, m.uriObj());
        synchronized (PAGE_COUNTS) {
            PAGE_COUNTS.put(m.uri, n);
        }
        return n;
    }

    private void install(List<Slide> list, int docIndex, int page) {
        slides = list;
        pdfPage[0] = -1;
        int pos = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).doc == docIndex) {
                pos = i;
                break;
            }
        }
        Slide s = list.get(pos);
        if (s.page >= 0) pos += Math.max(0, Math.min(page, s.pageCount - 1)); // first slide of the doc is page 0
        else if (s.item.pdf) s.hint = page;

        adapter = new ViewerAdapter(this, slides, new Runnable() {
            @Override
            public void run() {
                if (!annotating) setChrome(!chrome);
            }
        }, new ViewerAdapter.PdfPageCallback() {
            @Override
            public void onPdfPage(int itemPosition, int p, int count) {
                if (itemPosition == pager.getCurrentItem()) {
                    pdfPage[0] = p;
                    pdfPage[1] = count;
                    updateBottom();
                }
            }
        });
        adapter.setAnnotationState(annotating, penColor, penWidth);
        pager.setAdapter(adapter);
        pager.setCurrentItem(pos, false);
        updateTop();
        updateBottom();
        updateModeBtn();
        updateAnnotateUi();
    }

    private void toggleMode() {
        Slide s = current();
        int doc = s != null ? s.doc : 0;
        int page = 0;
        if (s != null) {
            if (s.page >= 0) page = s.page;
            else if (s.item.pdf && pdfPage[0] >= 0) page = pdfPage[0];
        }
        slideMode = !slideMode;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_SLIDE, slideMode).apply();
        AppBackup.syncSettingsAsync(this);
        Toast.makeText(this, slideMode
                ? Lang.t(this, "PDF: one slide per page", "PDF: satu slide per halaman")
                : Lang.t(this, "PDF: scroll per document", "PDF: scroll per dokumen"), Toast.LENGTH_SHORT).show();
        updateModeBtn();
        applySlides(doc, page);
    }

    private Slide current() {
        int i = pager == null ? -1 : pager.getCurrentItem();
        return i >= 0 && i < slides.size() ? slides.get(i) : null;
    }

    // ------------------------------------------------------------------ chrome

    private void updateTop() {
        Slide s = current();
        if (s == null) return;
        String label = s.item.mark.isEmpty() ? s.item.name : (s.item.name + "  [" + s.item.mark + "]");
        top.setText(label + "   •   " + (s.doc + 1) + " / " + items.size());
        updateRotateBtn();
    }

    private void updateRotateBtn() {
        if (rotateBtn == null) return;
        Slide s = current();
        boolean canRot = s != null && MediaRotator.canRotate(s.item);
        rotateBtn.setVisibility(chrome && !annotating && canRot ? View.VISIBLE : View.GONE);
    }

    private void rotateCurrent() {
        final Slide s = current();
        if (s == null || !MediaRotator.canRotate(s.item)) return;
        top.removeCallbacks(autoHide);
        final int targetPage = s.page >= 0 ? s.page : -1;
        final int resumePage = s.page >= 0 ? s.page : Math.max(0, pdfPage[0]);
        RotateUi.show(this, java.util.Collections.singletonList(s.item), targetPage, new Runnable() {
            @Override
            public void run() {
                applySlides(s.doc, resumePage);
                top.postDelayed(autoHide, 2500);
            }
        });
    }

    private void updateBottom() {
        Slide s = current();
        boolean show = false;
        if (s != null) {
            if (s.page >= 0) {
                bottom.setText(Lang.t(this, "Page ", "Halaman ") + (s.page + 1) + " / " + s.pageCount);
                show = true;
            } else if (s.item.pdf && pdfPage[0] >= 0) {
                bottom.setText(Lang.t(this, "Page ", "Halaman ") + (pdfPage[0] + 1) + " / " + pdfPage[1]);
                show = true;
            }
        }
        bottom.setVisibility(show && chrome ? View.VISIBLE : View.GONE);
    }

    private void updateModeBtn() {
        if (modeBtn == null) return;
        UiStyle.setBtnContent(this, modeBtn, slideMode ? "PDF: Slide" : "PDF: Scroll", R.drawable.ic_pdf_mode, Color.WHITE, 16);
        modeBtn.setVisibility(hasPdf && chrome ? View.VISIBLE : View.GONE);
    }

    private void setChrome(boolean show) {
        if (annotating) show = true;
        chrome = show;
        top.removeCallbacks(autoHide);
        top.setVisibility(show ? View.VISIBLE : View.GONE);
        if (annotateBtn != null) annotateBtn.setVisibility(show ? View.VISIBLE : View.GONE);
        updateRotateBtn();
        updateBottom();
        updateModeBtn();
        if (Build.VERSION.SDK_INT < 16) {
            if (show) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            else getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
        int flags = View.SYSTEM_UI_FLAG_VISIBLE;
        if (!show) {
            flags = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
            if (Build.VERSION.SDK_INT >= 16) {
                flags |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            }
            if (Build.VERSION.SDK_INT >= 19) {
                flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            }
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    @Override
    public void onBackPressed() {
        if (annotating) {
            setAnnotating(false);
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ annotations UI

    private LinearLayout buildAnnotateBar(float d) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(0xEB1E242B);
        bar.setPadding((int) (10 * d), (int) (8 * d), (int) (10 * d), (int) (10 * d));
        bar.setClickable(true);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        colorRow.setGravity(Gravity.CENTER_VERTICAL);
        swatchViews.clear();

        int sz = (int) (32 * d);
        int mr = (int) (8 * d);
        for (final int col : PALETTE) {
            View sw = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            lp.rightMargin = mr;
            sw.setLayoutParams(lp);
            sw.setTag(col);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setPenColor(col);
                }
            });
            swatchViews.add(sw);
            colorRow.addView(sw);
        }

        customColorBtn = new ImageView(this);
        customColorBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        customColorBtn.setPadding((int) (6 * d), (int) (6 * d), (int) (6 * d), (int) (6 * d));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(sz, sz);
        customColorBtn.setLayoutParams(clp);
        customColorBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showColorPickerDialog();
            }
        });
        colorRow.addView(customColorBtn);

        hsv.addView(colorRow);
        bar.addView(hsv);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = (int) (8 * d);
        actionRow.setLayoutParams(arLp);

        widthBtns.clear();
        String[] widthLabels = Lang.isId(this) ? WIDTH_LABELS_ID : WIDTH_LABELS_EN;
        for (int i = 0; i < WIDTHS.length; i++) {
            final float w = WIDTHS[i];
            TextView b = barButton(d, widthLabels[i], 0, 0xFF334155);
            b.setTag(w);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
            lp.rightMargin = (int) (6 * d);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setPenWidth(w);
                }
            });
            widthBtns.add(b);
            actionRow.addView(b);
        }

        View spacer = new View(this);
        actionRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView undoBtn = barButton(d, "Undo", R.drawable.ic_undo, 0xFF334155);
        ((LinearLayout.LayoutParams) undoBtn.getLayoutParams()).rightMargin = (int) (6 * d);
        undoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (adapter != null && pager != null) {
                    if (!adapter.undoAt(pager.getCurrentItem())) {
                        Toast.makeText(ViewerActivity.this,
                                Lang.t(ViewerActivity.this, "No strokes to undo", "Tidak ada coretan untuk dibatalkan"),
                                Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });
        actionRow.addView(undoBtn);

        TextView clearBtn = barButton(d, Lang.t(this, "Clear", "Hapus"), R.drawable.ic_delete, 0xFF991B1B);
        ((LinearLayout.LayoutParams) clearBtn.getLayoutParams()).rightMargin = (int) (6 * d);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (adapter == null || pager == null) return;
                final int pos = pager.getCurrentItem();
                if (!adapter.hasAnnotationsAt(pos)) {
                    Toast.makeText(ViewerActivity.this,
                            Lang.t(ViewerActivity.this, "No annotations on this page yet", "Belum ada coretan di halaman ini"),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                new AlertDialog.Builder(ViewerActivity.this)
                        .setTitle(Lang.t(ViewerActivity.this, "Clear annotations", "Hapus anotasi"))
                        .setMessage(Lang.t(ViewerActivity.this,
                                "Clear all strokes on this page/document?",
                                "Hapus semua coretan di halaman/dokumen ini?"))
                        .setPositiveButton(Lang.t(ViewerActivity.this, "Clear", "Hapus"), new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                adapter.clearAt(pos);
                            }
                        })
                        .setNegativeButton(Lang.t(ViewerActivity.this, "Cancel", "Batal"), null)
                        .show();
            }
        });
        actionRow.addView(clearBtn);

        TextView doneBtn = barButton(d, Lang.t(this, "Done", "Selesai"), R.drawable.ic_check, UiStyle.EMERALD);
        doneBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAnnotating(false);
            }
        });
        actionRow.addView(doneBtn);

        bar.addView(actionRow);
        refreshAnnotateBar();
        return bar;
    }

    private TextView barButton(float d, String text, int iconRes, int bgColor) {
        TextView t = new TextView(this);
        t.setTextColor(Color.WHITE);
        t.setTextSize(12.5f);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding((int) (10 * d), (int) (6 * d), (int) (10 * d), (int) (6 * d));
        UiStyle.setBtnContent(this, t, text, iconRes, Color.WHITE, 15);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(8 * d);
        UiStyle.setBg(t, gd);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    private void setAnnotating(boolean on) {
        annotating = on;
        if (pager != null) pager.setUserInputEnabled(!on);
        if (adapter != null) adapter.setAnnotationState(on, penColor, penWidth);
        if (on) {
            top.removeCallbacks(autoHide);
            setChrome(true);
        } else {
            top.removeCallbacks(autoHide);
            top.postDelayed(autoHide, 2500);
        }
        updateAnnotateUi();
    }

    private void updateAnnotateUi() {
        if (annotateBar != null) annotateBar.setVisibility(annotating ? View.VISIBLE : View.GONE);
        if (annotateBtn != null) {
            if (annotating) {
                GradientDrawable gd = new GradientDrawable();
                gd.setColor(0xEB059669);
                gd.setCornerRadius(8 * density);
                UiStyle.setBg(annotateBtn, gd);
                UiStyle.setBtnContent(this, annotateBtn, Lang.t(this, "Annotating", "Anotasi (Aktif)"), R.drawable.ic_edit, Color.WHITE, 16);
            } else {
                annotateBtn.setBackgroundResource(R.drawable.bg_overlay);
                UiStyle.setBtnContent(this, annotateBtn, Lang.t(this, "Annotate", "Anotasi"), R.drawable.ic_edit, Color.WHITE, 16);
            }
        }
        if (bottom != null && bottom.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams blp = (FrameLayout.LayoutParams) bottom.getLayoutParams();
            blp.bottomMargin = (int) ((annotating ? 116 : 16) * density);
            bottom.setLayoutParams(blp);
        }
        refreshAnnotateBar();
        updateRotateBtn();
    }

    private void setPenColor(int color) {
        penColor = color;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_COLOR, color).apply();
        AppBackup.syncSettingsAsync(this);
        if (adapter != null) adapter.setAnnotationState(annotating, penColor, penWidth);
        refreshAnnotateBar();
        updateRotateBtn();
    }

    private void setPenWidth(float w) {
        penWidth = w;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putFloat(KEY_WIDTH, w).apply();
        AppBackup.syncSettingsAsync(this);
        if (adapter != null) adapter.setAnnotationState(annotating, penColor, penWidth);
        refreshAnnotateBar();
        updateRotateBtn();
    }

    private void refreshAnnotateBar() {
        boolean isPreset = false;
        for (View sw : swatchViews) {
            int col = (Integer) sw.getTag();
            boolean sel = col == penColor;
            if (sel) isPreset = true;
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(col);
            if (sel) gd.setStroke((int) (3 * density), 0xFFFFFFFF);
            else gd.setStroke((int) (1 * density), 0x66FFFFFF);
            UiStyle.setBg(sw, gd);
        }
        if (customColorBtn != null) {
            int bgCol = !isPreset ? penColor : 0xFF334155;
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(bgCol);
            if (!isPreset) gd.setStroke((int) (3 * density), 0xFFFFFFFF);
            else gd.setStroke((int) (1 * density), 0x66FFFFFF);
            UiStyle.setBg(customColorBtn, gd);
            double lum = (0.299 * Color.red(bgCol) + 0.587 * Color.green(bgCol) + 0.114 * Color.blue(bgCol));
            int iconCol = lum > 170 ? 0xFF1E293B : Color.WHITE;
            customColorBtn.setImageDrawable(UiStyle.tintedIcon(this, R.drawable.ic_palette, iconCol, 18));
        }
        for (TextView b : widthBtns) {
            float w = (Float) b.getTag();
            boolean sel = Math.abs(w - penWidth) < 0.0005f;
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(sel ? UiStyle.EMERALD : 0xFF334155);
            gd.setCornerRadius(8 * density);
            UiStyle.setBg(b, gd);
        }
    }

    private void showColorPickerDialog() {
        float d = density;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding((int) (20 * d), (int) (16 * d), (int) (20 * d), (int) (8 * d));

        final View preview = new View(this);
        LinearLayout.LayoutParams pvp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (48 * d));
        pvp.bottomMargin = (int) (12 * d);
        preview.setLayoutParams(pvp);
        panel.addView(preview);

        final int[] rgb = {Color.red(penColor), Color.green(penColor), Color.blue(penColor)};
        final TextView hexTv = new TextView(this);
        hexTv.setGravity(Gravity.CENTER);
        hexTv.setTextSize(14);
        panel.addView(hexTv);

        final Runnable updatePreview = new Runnable() {
            @Override
            public void run() {
                int c = Color.rgb(rgb[0], rgb[1], rgb[2]);
                GradientDrawable gd = new GradientDrawable();
                gd.setColor(c);
                gd.setCornerRadius(8 * density);
                gd.setStroke((int) (1 * density), 0x44000000);
                UiStyle.setBg(preview, gd);
                hexTv.setText(String.format("#%02X%02X%02X", rgb[0], rgb[1], rgb[2]));
            }
        };
        updatePreview.run();

        String[] labels = {
                Lang.t(this, "Red (R)", "Merah (R)"),
                Lang.t(this, "Green (G)", "Hijau (G)"),
                Lang.t(this, "Blue (B)", "Biru (B)")
        };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView lbl = new TextView(this);
            lbl.setText(labels[i] + ": " + rgb[i]);
            lbl.setPadding(0, (int) (8 * d), 0, (int) (2 * d));
            panel.addView(lbl);
            final TextView lblRef = lbl;
            final String prefix = labels[i];
            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress(rgb[i]);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    rgb[idx] = progress;
                    lblRef.setText(prefix + ": " + progress);
                    updatePreview.run();
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                }
            });
            panel.addView(sb);
        }

        new AlertDialog.Builder(this)
                .setTitle(Lang.t(this, "Pick Custom Color", "Pilih Warna Kustom"))
                .setView(panel)
                .setPositiveButton(Lang.t(this, "Use", "Pakai"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        setPenColor(Color.rgb(rgb[0], rgb[1], rgb[2]));
                    }
                })
                .setNegativeButton(Lang.t(this, "Cancel", "Batal"), null)
                .show();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && top != null && !chrome) setChrome(false);
    }

    /** Fills items with the siblings (same folder, name order) of the opened file when its path is known. */
    private int buildFromViewIntent(Uri data) {
        File f = resolvePath(data);
        if (f != null && f.isFile() && f.getParentFile() != null) {
            List<MediaItem> sib = MediaScanner.listFolder(f.getParentFile());
            for (int i = 0; i < sib.size(); i++) {
                if (new File(Uri.parse(sib.get(i).uri).getPath()).equals(f)) {
                    items = sib;
                    return i;
                }
            }
        }
        items.add(MediaItem.fromUri(this, data));
        return 0;
    }

    private File resolvePath(Uri u) {
        if ("file".equals(u.getScheme()) && u.getPath() != null) return new File(u.getPath());
        if ("content".equals(u.getScheme()) && "com.android.externalstorage.documents".equals(u.getAuthority())) {
            String seg = u.getLastPathSegment(); // e.g. "primary:Download/a.pdf"
            if (seg == null) return null;
            int c = seg.indexOf(':');
            if (c < 0) return null;
            String vol = seg.substring(0, c), rel = seg.substring(c + 1);
            File base = "primary".equals(vol) ? Environment.getExternalStorageDirectory() : new File("/storage/" + vol);
            return new File(base, rel);
        }
        return null;
    }
}
