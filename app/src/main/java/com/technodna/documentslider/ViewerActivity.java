package com.technodna.documentslider;

import android.content.Intent;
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
import java.util.List;

/** Full-window viewer. Swipe left/right to move through the list (folder order or album order). */
public class ViewerActivity extends AppCompatActivity {
    public static final String EXTRA_START = "start";

    private List<MediaItem> items;
    private ViewPager2 pager;
    private TextView top, bottom;
    private boolean chrome = true;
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

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        pager = new ViewPager2(this);
        pager.setOffscreenPageLimit(1);
        pager.setAdapter(new ViewerAdapter(this, items, new Runnable() {
            @Override
            public void run() {
                setChrome(!chrome);
            }
        }, new ViewerAdapter.PdfPageCallback() {
            @Override
            public void onPdfPage(int itemPosition, int page, int count) {
                if (itemPosition == pager.getCurrentItem()) {
                    pdfPage[0] = page;
                    pdfPage[1] = count;
                    updateBottom();
                }
            }
        }));
        root.addView(pager, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        float d = getResources().getDisplayMetrics().density;
        top = overlay(d);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tlp.topMargin = (int) (12 * d);
        root.addView(top, tlp);

        bottom = overlay(d);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = (int) (16 * d);
        root.addView(bottom, blp);

        setContentView(root);

        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                pdfPage[0] = -1;
                updateTop();
                updateBottom();
            }
        });
        pager.setCurrentItem(start, false);
        updateTop();
        updateBottom();
        top.postDelayed(autoHide, 2500);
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

    private void updateTop() {
        int i = pager.getCurrentItem();
        if (i < 0 || i >= items.size()) return;
        top.setText(items.get(i).name + "   •   " + (i + 1) + " / " + items.size());
    }

    private void updateBottom() {
        int i = pager.getCurrentItem();
        boolean isPdf = i >= 0 && i < items.size() && items.get(i).pdf && pdfPage[0] >= 0;
        if (isPdf) bottom.setText("Halaman " + (pdfPage[0] + 1) + " / " + pdfPage[1]);
        bottom.setVisibility(isPdf && chrome ? View.VISIBLE : View.GONE);
    }

    private void setChrome(boolean show) {
        chrome = show;
        top.removeCallbacks(autoHide);
        top.setVisibility(show ? View.VISIBLE : View.GONE);
        updateBottom();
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
