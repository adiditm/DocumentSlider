package com.technodna.documentslider;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Minimal directory browser. Pick a folder to open all its images / PDFs. */
public class FolderBrowserActivity extends BaseActivity {
    /** Boolean extra: return the chosen folder instead of opening it. */
    public static final String EXTRA_PICK = "pick";
    public static final String EXTRA_RESULT_PATH = "path";

    private boolean pickMode;
    private File current; // null = list of storage roots
    private Map<File, String> roots;
    private final List<File> allEntries = new ArrayList<>();
    private final List<String> allLabels = new ArrayList<>();
    private final List<File> entries = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private SearchBox searchBox;
    private TextView pathView;
    private Button openBtn;
    private int token;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pickMode = getIntent().getBooleanExtra(EXTRA_PICK, false);
        setTitle(pickMode
                ? Lang.t(this, "Select Search Folder", "Pilih folder pencarian")
                : Lang.t(this, "Open Folder", "Buka Folder"));
        roots = MediaScanner.storageRoots(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFocusableInTouchMode(true);
        root.requestFocus();

        pathView = new TextView(this);
        pathView.setPadding(dp(14), dp(12), dp(14), dp(12));
        pathView.setBackgroundColor(Color.WHITE);
        pathView.setTextColor(UiStyle.PRIMARY_DARK);
        pathView.setTextSize(14);
        pathView.setGravity(Gravity.CENTER_VERTICAL);
        UiStyle.setBtnContent(this, pathView, "", R.drawable.ic_folder, UiStyle.AMBER, 18);
        root.addView(pathView);

        searchBox = new SearchBox(this, Lang.t(this, "Search folder name…", "Cari nama folder…"),
                new SearchBox.OnChange() {
                    @Override
                    public void onQueryChanged(String query) {
                        applySearchFilter();
                    }
                });
        root.addView(searchBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View div = new View(this);
        div.setBackgroundColor(UiStyle.BORDER_LIGHT);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        ListView list = new ListView(this);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override
            public View getView(int pos, View cv, ViewGroup parent) {
                LinearLayout row = new LinearLayout(FolderBrowserActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                boolean isUp = entries.get(pos) == null;
                ImageView iv = new ImageView(FolderBrowserActivity.this);
                iv.setImageDrawable(UiStyle.tintedIcon(FolderBrowserActivity.this,
                        isUp ? R.drawable.ic_arrow_up : R.drawable.ic_folder,
                        isUp ? UiStyle.BLUE : UiStyle.AMBER, 20));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(20), dp(20));
                ilp.rightMargin = dp(12);
                row.addView(iv, ilp);

                TextView tv = new TextView(FolderBrowserActivity.this);
                tv.setText(labels.get(pos));
                tv.setTextSize(15.5f);
                tv.setTextColor(isUp ? UiStyle.BLUE : 0xFF1E293B);
                row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                File f = entries.get(pos);
                if (f == null) {
                    goUp();
                } else {
                    show(f);
                }
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        openBtn = UiStyle.styledBtn(this, Lang.t(this, "Choose a folder", "Pilih sebuah folder"),
                R.drawable.ic_open, UiStyle.PRIMARY, Color.WHITE, 0);
        openBtn.setGravity(Gravity.CENTER);
        openBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (current == null) return;
                if (pickMode) { // used to narrow a search: hand the folder back to the caller
                    Intent r = new Intent();
                    r.putExtra(EXTRA_RESULT_PATH, current.getAbsolutePath());
                    setResult(RESULT_OK, r);
                    finish();
                    return;
                }
                Intent i = new Intent(FolderBrowserActivity.this, MediaGridActivity.class);
                i.putExtra(MediaGridActivity.EXTRA_MODE, MediaGridActivity.MODE_FOLDER);
                i.putExtra(MediaGridActivity.EXTRA_PATH, current.getAbsolutePath());
                startActivity(i);
            }
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.setMargins(dp(12), dp(8), dp(12), dp(12));
        root.addView(openBtn, olp);

        setContentView(root);
        show(null);
    }

    private boolean isRoot(File f) {
        for (File r : roots.keySet()) if (r.getAbsolutePath().equals(f.getAbsolutePath())) return true;
        return false;
    }

    private void goUp() {
        if (current == null) return;
        if (isRoot(current) || current.getParentFile() == null) show(null);
        else show(current.getParentFile());
    }

    private void show(final File dir) {
        current = dir;
        if (searchBox != null) searchBox.clear(false);
        allEntries.clear();
        allLabels.clear();
        if (dir == null) {
            pathView.setText(Lang.t(this, "Select storage", "Pilih penyimpanan"));
            for (Map.Entry<File, String> e : roots.entrySet()) {
                allEntries.add(e.getKey());
                allLabels.add(e.getValue());
            }
            openBtn.setEnabled(false);
            UiStyle.setBtnContent(this, openBtn, Lang.t(this, "Choose a folder", "Pilih sebuah folder"),
                    R.drawable.ic_folder, UiStyle.NEUTRAL_FG, 18);
            openBtn.setTextColor(UiStyle.NEUTRAL_FG);
        } else {
            pathView.setText(dir.getAbsolutePath());
            allEntries.add(null);
            allLabels.add(Lang.t(this, "Up to parent folder (..)", "Kembali ke folder induk (..)"));
            for (File f : MediaScanner.listSubfolders(dir)) {
                allEntries.add(f);
                allLabels.add(f.getName());
            }
            openBtn.setEnabled(true);
            int iconRes = pickMode ? R.drawable.ic_check : R.drawable.ic_open;
            openBtn.setTextColor(Color.WHITE);
            UiStyle.setBtnContent(this, openBtn,
                    pickMode ? Lang.t(this, "Select this folder", "Pilih folder ini")
                            : Lang.t(this, "Open this folder…", "Buka folder ini…"),
                    iconRes, Color.WHITE, 18);
            final int my = ++token;
            Bg.call(new java.util.concurrent.Callable<Integer>() {
                @Override
                public Integer call() {
                    return MediaScanner.countMedia(dir);
                }
            }, new Bg.Callback<Integer>() {
                @Override
                public void done(Integer n) {
                    if (my != token || n == null) return;
                    UiStyle.setBtnContent(FolderBrowserActivity.this, openBtn,
                            (pickMode ? Lang.t(FolderBrowserActivity.this, "Select this folder", "Pilih folder ini")
                                    : Lang.t(FolderBrowserActivity.this, "Open this folder", "Buka folder ini"))
                                    + "  (" + n + " " + Lang.t(FolderBrowserActivity.this, "items", "item") + ")",
                            pickMode ? R.drawable.ic_check : R.drawable.ic_open, Color.WHITE, 18);
                }
            });
        }
        applySearchFilter();
    }

    private void applySearchFilter() {
        String q = searchBox == null ? "" : searchBox.query();
        entries.clear();
        labels.clear();
        for (int i = 0; i < allEntries.size(); i++) {
            File f = allEntries.get(i);
            String lbl = allLabels.get(i);
            if (f == null || SearchBox.matches(lbl, q)) {
                entries.add(f);
                labels.add(lbl);
            }
        }
        adapter.notifyDataSetChanged();
    }

    @Override
    public void onBackPressed() {
        if (current != null) goUp();
        else super.onBackPressed();
    }
}
