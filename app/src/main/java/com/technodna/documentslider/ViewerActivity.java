package com.technodna.documentslider;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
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
    private static final String PREFS = "viewer", KEY_SLIDE = "pdfSlide";

    /** Page counts of PDFs, so switching modes again does not reopen every file. */
    private static final Map<String, Integer> PAGE_COUNTS = new HashMap<>();

    private List<MediaItem> items;
    private List<Slide> slides = new ArrayList<>();
    private ViewPager2 pager;
    private TextView top, bottom, modeBtn, busy;
    private boolean chrome = true, slideMode, hasPdf;
    private int buildToken;
    private final int[] pdfPage = {-1, 0};
    private final Runnable autoHide = new Runnable() {
        @Override
        public void run() {
            setChrome(false);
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
            Toast.makeText(this, "Tidak ada yang bisa ditampilkan", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        start = Math.max(0, Math.min(items.size() - 1, start));
        for (MediaItem m : items) hasPdf |= m.pdf;
        slideMode = hasPdf && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_SLIDE, false);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        pager = new ViewPager2(this);
        pager.setOffscreenPageLimit(1);
        root.addView(pager, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        float d = getResources().getDisplayMetrics().density;
        top = overlay(d);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tlp.topMargin = (int) (12 * d);
        root.addView(top, tlp);

        modeBtn = overlay(d);
        modeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleMode();
            }
        });
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        mlp.topMargin = (int) (56 * d);
        mlp.rightMargin = (int) (12 * d);
        root.addView(modeBtn, mlp);

        bottom = overlay(d);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = (int) (16 * d);
        root.addView(bottom, blp);

        busy = overlay(d);
        busy.setText("Menyiapkan halaman PDF…");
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
        t.setMaxLines(1);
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

        pager.setAdapter(new ViewerAdapter(this, slides, new Runnable() {
            @Override
            public void run() {
                setChrome(!chrome);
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
        }));
        pager.setCurrentItem(pos, false);
        updateTop();
        updateBottom();
        updateModeBtn();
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
        Toast.makeText(this, slideMode ? "PDF: satu slide per halaman" : "PDF: scroll per dokumen", Toast.LENGTH_SHORT).show();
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
        top.setText(s.item.name + "   •   " + (s.doc + 1) + " / " + items.size());
    }

    private void updateBottom() {
        Slide s = current();
        boolean show = false;
        if (s != null) {
            if (s.page >= 0) {
                bottom.setText("Halaman " + (s.page + 1) + " / " + s.pageCount);
                show = true;
            } else if (s.item.pdf && pdfPage[0] >= 0) {
                bottom.setText("Halaman " + (pdfPage[0] + 1) + " / " + pdfPage[1]);
                show = true;
            }
        }
        bottom.setVisibility(show && chrome ? View.VISIBLE : View.GONE);
    }

    private void updateModeBtn() {
        if (modeBtn == null) return;
        modeBtn.setText(slideMode ? "PDF: Slide  ⇄" : "PDF: Scroll  ⇄");
        modeBtn.setVisibility(hasPdf && chrome ? View.VISIBLE : View.GONE);
    }

    private void setChrome(boolean show) {
        chrome = show;
        top.removeCallbacks(autoHide);
        top.setVisibility(show ? View.VISIBLE : View.GONE);
        updateBottom();
        updateModeBtn();
        getWindow().getDecorView().setSystemUiVisibility(show ? View.SYSTEM_UI_FLAG_VISIBLE
                : (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY));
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
