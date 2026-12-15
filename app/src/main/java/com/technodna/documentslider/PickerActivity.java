package com.technodna.documentslider;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Gallery-style picker: finds every image/PDF on the device (like a gallery app), lets the user filter by folder,
 * multi-select, and append the selection to an album.
 */
public class PickerActivity extends BaseActivity implements MediaAdapter.Listener {
    public static final String EXTRA_ALBUM_ID = "album_id";

    private String albumId;
    private List<MediaItem> all = new ArrayList<>();
    private final List<MediaItem> shown = new ArrayList<>();
    private final List<String> folderKeys = new ArrayList<>(); // "" = all
    private MediaAdapter adapter;
    private Spinner spinner;
    private FilterBar filterBar;
    private Button addBtn;
    private ProgressBar progress;
    private TextView empty;
    private int scanToken;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        albumId = getIntent().getStringExtra(EXTRA_ALBUM_ID);
        AlbumStore.Album a = AlbumStore.get(this).find(albumId);
        if (a == null) {
            finish();
            return;
        }
        setTitle("Tambah ke \"" + a.name + "\"");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        spinner = new Spinner(this);
        spinner.setPadding(dp(8), dp(4), dp(8), dp(4));
        root.addView(spinner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        filterBar = new FilterBar(this, new FilterBar.OnChange() {
            @Override
            public void onFilterChanged(int mask) {
                applyFilter(spinner.getSelectedItemPosition());
            }
        });
        root.addView(filterBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout mid = new FrameLayout(this);
        RecyclerView rv = new RecyclerView(this);
        int span = Math.max(2, getResources().getDisplayMetrics().widthPixels / dp(120));
        rv.setLayoutManager(new GridLayoutManager(this, span));
        adapter = new MediaAdapter(shown, 320, this);
        adapter.selectMode = true;
        rv.setAdapter(adapter);
        mid.addView(rv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        empty = new TextView(this);
        empty.setTextColor(Color.GRAY);
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setVisibility(View.GONE);
        mid.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        progress = new ProgressBar(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(48), dp(48));
        plp.gravity = android.view.Gravity.CENTER;
        mid.addView(progress, plp);
        root.addView(mid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addBtn = new Button(this);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                commit();
            }
        });
        root.addView(addBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        updateButton();

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                applyFilter(pos);
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });

        withStorage(new Runnable() {
            @Override
            public void run() {
                scan(false);
            }
        });
    }

    private void scan(final boolean deep) {
        final int my = ++scanToken;
        progress.setVisibility(View.VISIBLE);
        if (deep) Toast.makeText(this, "Memindai seluruh penyimpanan…", Toast.LENGTH_SHORT).show();
        Bg.call(new Callable<List<MediaItem>>() {
            @Override
            public List<MediaItem> call() {
                return MediaScanner.scanAll(PickerActivity.this, deep);
            }
        }, new Bg.Callback<List<MediaItem>>() {
            @Override
            public void done(List<MediaItem> r) {
                if (my != scanToken) return;
                progress.setVisibility(View.GONE);
                all = r == null ? new ArrayList<MediaItem>() : r;
                Collections.sort(all, MediaItem.BY_FOLDER_THEN_NAME);
                buildSpinner();
            }
        });
    }

    private void buildSpinner() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (MediaItem m : all) {
            Integer c = counts.get(m.folder);
            counts.put(m.folder, c == null ? 1 : c + 1);
        }
        folderKeys.clear();
        List<String> labels = new ArrayList<>();
        folderKeys.add("");
        labels.add("Semua folder  (" + all.size() + ")");
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            folderKeys.add(e.getKey());
            File f = new File(e.getKey());
            String parent = f.getParentFile() == null ? "" : f.getParentFile().getName() + "/";
            labels.add(parent + f.getName() + "  (" + e.getValue() + ")");
        }
        spinner.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        applyFilter(0);
    }

    private void applyFilter(int pos) {
        if (pos < 0 || pos >= folderKeys.size()) return;
        String key = folderKeys.get(pos);
        shown.clear();
        int mask = filterBar.mask();
        for (MediaItem m : all) {
            if ((key.isEmpty() || m.folder.equals(key)) && (m.kind & mask) != 0) shown.add(m);
        }
        adapter.notifyDataSetChanged();
        empty.setText("Tidak ada file ditemukan.\nCoba ubah filter di atas atau menu \"Pindai ulang penyimpanan\".");
        empty.setVisibility(shown.isEmpty() && progress.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);
    }

    private void updateButton() {
        int n = adapter.selected.size();
        addBtn.setEnabled(n > 0);
        addBtn.setText(n == 0 ? "Pilih gambar / PDF" : "Tambahkan " + n + " item ke album");
    }

    private void commit() {
        List<MediaItem> chosen = new ArrayList<>();
        for (MediaItem m : all) if (adapter.selected.contains(m.uri)) chosen.add(m);
        int added = AlbumStore.get(this).addItems(albumId, chosen);
        Toast.makeText(this, added + " item ditambahkan", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    public void onClick(int pos) {
        MediaItem it = shown.get(pos);
        if (!adapter.selected.remove(it.uri)) adapter.selected.add(it.uri);
        adapter.notifyItemChanged(pos);
        updateButton();
    }

    @Override
    public void onLongClick(int pos) {
        // long press = preview the item full screen
        List<MediaItem> one = new ArrayList<>();
        one.add(shown.get(pos));
        Session.set(one, "Pratinjau");
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra(ViewerActivity.EXTRA_START, 0);
        startActivity(i);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, "Pilih semua yang tampil").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, 2, 1, "Kosongkan pilihan").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.add(0, 3, 2, "Pindai ulang penyimpanan").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem mi) {
        switch (mi.getItemId()) {
            case 1:
                for (MediaItem m : shown) adapter.selected.add(m.uri);
                adapter.notifyDataSetChanged();
                updateButton();
                return true;
            case 2:
                adapter.selected.clear();
                adapter.notifyDataSetChanged();
                updateButton();
                return true;
            case 3:
                withStorage(new Runnable() {
                    @Override
                    public void run() {
                        scan(true);
                    }
                });
                return true;
            default:
                return super.onOptionsItemSelected(mi);
        }
    }
}
