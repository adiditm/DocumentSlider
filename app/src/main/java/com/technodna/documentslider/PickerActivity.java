package com.technodna.documentslider;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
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
 * Gallery-style picker: finds images / PDFs / Word files on the device, narrowed by
 * - type filter (Gambar / PDF / Dokumen),
 * - a search folder chosen from the folder tree (includes its subfolders),
 * - a drop-down of the folders that actually contain files.
 * Two uses: add the selection to an album (EXTRA_ALBUM_ID), or just open the selection (EXTRA_OPEN).
 */
public class PickerActivity extends BaseActivity implements MediaAdapter.Listener {
    public static final String EXTRA_ALBUM_ID = "album_id";
    public static final String EXTRA_OPEN = "open";

    private static final int REQ_FOLDER = 11;
    private static final int REQ_SYSTEM_PICK = 12;

    private String albumId;
    private boolean openMode;
    private File scope; // null = whole device

    private List<MediaItem> all = new ArrayList<>();
    private final List<MediaItem> shown = new ArrayList<>();
    private final List<String> folderKeys = new ArrayList<>(); // "" = all
    private MediaAdapter adapter;
    private Spinner spinner;
    private FilterBar filterBar;
    private TextView scopeLabel;
    private Button scopeClear;
    private Button addBtn;
    private ProgressBar progress;
    private TextView empty;
    private int scanToken;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        openMode = getIntent().getBooleanExtra(EXTRA_OPEN, false);
        albumId = getIntent().getStringExtra(EXTRA_ALBUM_ID);
        if (openMode) {
            setTitle("Buka File");
        } else {
            AlbumStore.Album a = AlbumStore.get(this).find(albumId);
            if (a == null) {
                finish();
                return;
            }
            setTitle("Tambah ke \"" + a.name + "\"");
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // --- search folder row
        LinearLayout scopeRow = new LinearLayout(this);
        scopeRow.setOrientation(LinearLayout.HORIZONTAL);
        scopeRow.setGravity(Gravity.CENTER_VERTICAL);
        scopeRow.setBackgroundColor(Color.WHITE);
        scopeRow.setPadding(dp(8), dp(2), dp(8), dp(2));
        Button pick = new Button(this);
        pick.setText("📁 Pilih folder…");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(PickerActivity.this, FolderBrowserActivity.class);
                i.putExtra(FolderBrowserActivity.EXTRA_PICK, true);
                startActivityForResult(i, REQ_FOLDER);
            }
        });
        scopeRow.addView(pick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        scopeLabel = new TextView(this);
        scopeLabel.setTextSize(13);
        scopeLabel.setTextColor(Color.DKGRAY);
        scopeLabel.setPadding(dp(10), 0, dp(10), 0);
        scopeLabel.setMaxLines(2);
        scopeLabel.setEllipsize(android.text.TextUtils.TruncateAt.START);
        scopeRow.addView(scopeLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        scopeClear = new Button(this);
        scopeClear.setText("✕ Semua folder");
        scopeClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setScope(null);
            }
        });
        scopeRow.addView(scopeClear, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scopeRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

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
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(View.GONE);
        mid.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        progress = new ProgressBar(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(48), dp(48));
        plp.gravity = Gravity.CENTER;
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
        updateScopeRow();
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

    private void setScope(File f) {
        scope = f;
        updateScopeRow();
        withStorage(new Runnable() {
            @Override
            public void run() {
                scan(false);
            }
        });
    }

    private void updateScopeRow() {
        if (scope == null) {
            scopeLabel.setText("Mencari di semua folder");
            scopeClear.setVisibility(View.GONE);
        } else {
            scopeLabel.setText("Folder: " + scope.getAbsolutePath() + "  (+ subfolder)");
            scopeClear.setVisibility(View.VISIBLE);
        }
    }

    private void scan(final boolean deep) {
        final int my = ++scanToken;
        final File sc = scope;
        progress.setVisibility(View.VISIBLE);
        if (deep) Toast.makeText(this, "Memindai seluruh penyimpanan…", Toast.LENGTH_SHORT).show();
        Bg.call(new Callable<List<MediaItem>>() {
            @Override
            public List<MediaItem> call() {
                return sc != null ? MediaScanner.scanFolderTree(sc) : MediaScanner.scanAll(PickerActivity.this, deep);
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
        labels.add((scope == null ? "Semua folder" : "Folder ini + subfolder") + "  (" + all.size() + ")");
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
        empty.setText("Tidak ada file ditemukan.\nCoba ubah filter / folder di atas"
                + (scope == null ? " atau menu \"Pindai ulang penyimpanan\"." : "."));
        empty.setVisibility(shown.isEmpty() && progress.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);
    }

    private void updateButton() {
        int n = adapter.selected.size();
        addBtn.setEnabled(n > 0);
        if (n == 0) addBtn.setText("Pilih gambar / PDF / dokumen");
        else addBtn.setText(openMode ? "Buka " + n + " item" : "Tambahkan " + n + " item ke album");
    }

    private List<MediaItem> chosen() {
        List<MediaItem> chosen = new ArrayList<>();
        for (MediaItem m : all) if (adapter.selected.contains(m.uri)) chosen.add(m);
        return chosen;
    }

    private void commit() {
        List<MediaItem> chosen = chosen();
        if (chosen.isEmpty()) return;
        if (openMode) {
            Session.set(chosen, "File terpilih");
            Intent v = new Intent(this, ViewerActivity.class);
            v.putExtra(ViewerActivity.EXTRA_START, 0);
            startActivity(v);
        } else {
            int added = AlbumStore.get(this).addItems(albumId, chosen);
            Toast.makeText(this, added + " item ditambahkan", Toast.LENGTH_SHORT).show();
            finish();
        }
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
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_FOLDER) {
            String p = data.getStringExtra(FolderBrowserActivity.EXTRA_RESULT_PATH);
            if (p != null) setScope(new File(p));
        } else if (req == REQ_SYSTEM_PICK) {
            List<Uri> uris = new ArrayList<>();
            ClipData cd = data.getClipData();
            if (cd != null) {
                for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            List<MediaItem> items = new ArrayList<>();
            for (Uri u : uris) if (u != null) items.add(MediaItem.fromUri(this, u));
            if (items.isEmpty()) return;
            Collections.sort(items, MediaItem.BY_NAME);
            Session.set(items, "File terpilih");
            Intent v = new Intent(this, ViewerActivity.class);
            v.putExtra(ViewerActivity.EXTRA_START, 0);
            startActivity(v);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, "Pilih semua yang tampil").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, 2, 1, "Kosongkan pilihan").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.add(0, 3, 2, "Pindai ulang penyimpanan").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        if (openMode) menu.add(0, 4, 3, "Pemilih file sistem…").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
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
            case 4: {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "application/pdf", "application/msword",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                try {
                    startActivityForResult(Intent.createChooser(i, "Pilih gambar / PDF / dokumen"), REQ_SYSTEM_PICK);
                } catch (Exception e) {
                    Toast.makeText(this, "Tidak ada aplikasi pemilih file", Toast.LENGTH_LONG).show();
                }
                return true;
            }
            default:
                return super.onOptionsItemSelected(mi);
        }
    }
}
