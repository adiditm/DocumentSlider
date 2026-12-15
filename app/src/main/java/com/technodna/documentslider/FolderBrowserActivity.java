package com.technodna.documentslider;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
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
    private final List<File> entries = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private TextView pathView;
    private Button openBtn;
    private int token;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pickMode = getIntent().getBooleanExtra(EXTRA_PICK, false);
        if (pickMode) setTitle("Pilih folder pencarian");
        roots = MediaScanner.storageRoots(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        pathView = new TextView(this);
        pathView.setPadding(dp(16), dp(12), dp(16), dp(12));
        pathView.setBackgroundColor(Color.WHITE);
        pathView.setTextColor(getResources().getColor(R.color.primary_dark));
        pathView.setTextSize(14);
        root.addView(pathView);

        ListView list = new ListView(this);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels);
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

        openBtn = new Button(this);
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
        root.addView(openBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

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
        entries.clear();
        labels.clear();
        if (dir == null) {
            pathView.setText("Pilih penyimpanan");
            for (Map.Entry<File, String> e : roots.entrySet()) {
                entries.add(e.getKey());
                labels.add("📁  " + e.getValue());
            }
            openBtn.setEnabled(false);
            openBtn.setText("Pilih sebuah folder");
        } else {
            pathView.setText(dir.getAbsolutePath());
            entries.add(null);
            labels.add("⬆  ..");
            for (File f : MediaScanner.listSubfolders(dir)) {
                entries.add(f);
                labels.add("📁  " + f.getName());
            }
            openBtn.setEnabled(true);
            openBtn.setText(pickMode ? "Pilih folder ini" : "Buka folder ini…");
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
                    openBtn.setText((pickMode ? "Pilih folder ini" : "Buka folder ini")
                            + "  (" + n + " gambar/PDF/dokumen)");
                }
            });
        }
        adapter.notifyDataSetChanged();
    }

    @Override
    public void onBackPressed() {
        if (current != null) goUp();
        else super.onBackPressed();
    }
}
