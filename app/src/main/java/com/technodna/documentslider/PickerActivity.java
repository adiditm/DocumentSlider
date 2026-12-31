package com.technodna.documentslider;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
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
import android.widget.HorizontalScrollView;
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
    private SearchBox searchBox;
    private TextView scopeLabel;
    private Button scopeClear;
    private Button addBtn;
    private Button toAlbumBtn;
    private Button rotateBtn;
    private ProgressBar progress;
    private TextView empty;
    private int scanToken;
    private boolean rotateMode;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        openMode = getIntent().getBooleanExtra(EXTRA_OPEN, false);
        albumId = getIntent().getStringExtra(EXTRA_ALBUM_ID);
        if (openMode) {
            setTitle(Lang.t(this, "Open Files", "Buka File"));
        } else {
            AlbumStore.Album a = AlbumStore.get(this).find(albumId);
            if (a == null) {
                finish();
                return;
            }
            setTitle(Lang.t(this, "Add to \"" + a.name + "\"", "Tambah ke \"" + a.name + "\""));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFocusableInTouchMode(true);
        root.requestFocus();

        // --- search folder row
        LinearLayout scopeRow = new LinearLayout(this);
        scopeRow.setOrientation(LinearLayout.HORIZONTAL);
        scopeRow.setGravity(Gravity.CENTER_VERTICAL);
        scopeRow.setBackgroundColor(Color.WHITE);
        scopeRow.setPadding(dp(10), dp(6), dp(10), dp(4));
        Button pick = UiStyle.styledBtn(this, Lang.t(this, "Pick folder…", "Pilih folder…"), R.drawable.ic_folder, UiStyle.AMBER_SOFT, UiStyle.AMBER_DARK, 0);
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
        scopeLabel.setTextSize(12.5f);
        scopeLabel.setTextColor(0xFF475569);
        scopeLabel.setPadding(dp(10), 0, dp(8), 0);
        scopeLabel.setMaxLines(2);
        scopeLabel.setEllipsize(Build.VERSION.SDK_INT >= 21
                ? android.text.TextUtils.TruncateAt.START
                : android.text.TextUtils.TruncateAt.END);
        scopeRow.addView(scopeLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        scopeClear = UiStyle.styledBtn(this, Lang.t(this, "All", "Semua"), R.drawable.ic_clear_all, UiStyle.NEUTRAL_SOFT, UiStyle.NEUTRAL_FG, 0);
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
        spinner.setBackgroundColor(Color.WHITE);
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

        HorizontalScrollView actScroll = new HorizontalScrollView(this);
        actScroll.setHorizontalScrollBarEnabled(false);
        actScroll.setBackgroundColor(Color.WHITE);
        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(dp(10), dp(2), dp(10), dp(8));

        Button selAllBtn = UiStyle.styledBtn(this, Lang.t(this, "Select all", "Pilih semua"), R.drawable.ic_select_all, UiStyle.BLUE_SOFT, UiStyle.BLUE, 0);
        selAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectAllShown();
            }
        });
        actRow.addView(selAllBtn, pillLp());

        Button clearBtn = UiStyle.styledBtn(this, Lang.t(this, "Clear", "Kosongkan"), R.drawable.ic_clear_all, UiStyle.DANGER_SOFT, UiStyle.DANGER, 0);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearSelection();
            }
        });
        actRow.addView(clearBtn, pillLp());

        Button rescanBtn = UiStyle.styledBtn(this, Lang.t(this, "Rescan", "Pindai ulang"), R.drawable.ic_refresh, UiStyle.NEUTRAL_SOFT, UiStyle.NEUTRAL_FG, 0);
        rescanBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rescanStorage();
            }
        });
        actRow.addView(rescanBtn, pillLp());

        rotateBtn = UiStyle.styledBtn(this, Lang.t(this, "Rotate", "Putar"), R.drawable.ic_rotate, UiStyle.BLUE_SOFT, UiStyle.BLUE, 0);
        rotateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onRotateClicked();
            }
        });
        actRow.addView(rotateBtn, pillLp());

        if (openMode) {
            Button sysBtn = UiStyle.styledBtn(this, Lang.t(this, "System picker", "Pemilih sistem"), R.drawable.ic_open, UiStyle.PURPLE_SOFT, UiStyle.PURPLE, 0);
            sysBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSystemPicker();
                }
            });
            actRow.addView(sysBtn, pillLp());
        }
        actScroll.addView(actRow);
        root.addView(actScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        searchBox = new SearchBox(this, Lang.t(this, "Search file name…", "Cari nama file…"),
                new SearchBox.OnChange() {
                    @Override
                    public void onQueryChanged(String query) {
                        applyFilter(spinner.getSelectedItemPosition());
                    }
                });
        root.addView(searchBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        View div = new View(this);
        div.setBackgroundColor(UiStyle.BORDER_LIGHT);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        FrameLayout mid = new FrameLayout(this);
        RecyclerView rv = new RecyclerView(this);
        int span = Math.max(2, getResources().getDisplayMetrics().widthPixels / dp(165));
        rv.setLayoutManager(new GridLayoutManager(this, span));
        adapter = new MediaAdapter(shown, 440, this);
        adapter.selectMode = true;
        adapter.enableDoubleTap = openMode;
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

        addBtn = UiStyle.styledBtn(this, Lang.t(this, "Select images / PDFs / documents", "Pilih gambar / PDF / dokumen"), R.drawable.ic_file_search,
                openMode ? UiStyle.EMERALD : UiStyle.PRIMARY, Color.WHITE, 0);
        addBtn.setGravity(Gravity.CENTER);
        addBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                commit();
            }
        });
        if (openMode) {
            LinearLayout bottomRow = new LinearLayout(this);
            bottomRow.setOrientation(LinearLayout.HORIZONTAL);
            bottomRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brLp.setMargins(dp(10), dp(8), dp(10), dp(10));

            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            aLp.rightMargin = dp(8);
            bottomRow.addView(addBtn, aLp);

            toAlbumBtn = UiStyle.styledBtn(this, Lang.t(this, "To album", "Ke album"),
                    R.drawable.ic_album, UiStyle.PURPLE, Color.WHITE, 0);
            toAlbumBtn.setGravity(Gravity.CENTER);
            toAlbumBtn.setPadding(dp(14), dp(12), dp(14), dp(12));
            toAlbumBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addSelectedToAlbum();
                }
            });
            bottomRow.addView(toAlbumBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(bottomRow, brLp);
        } else {
            LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            abLp.setMargins(dp(10), dp(8), dp(10), dp(10));
            root.addView(addBtn, abLp);
        }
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

    private LinearLayout.LayoutParams pillLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        return lp;
    }

    private void selectAllShown() {
        for (MediaItem m : shown) adapter.selected.add(m.uri);
        adapter.notifyDataSetChanged();
        updateButton();
    }

    private void clearSelection() {
        adapter.selected.clear();
        adapter.notifyDataSetChanged();
        updateButton();
    }

    private void rescanStorage() {
        withStorage(new Runnable() {
            @Override
            public void run() {
                scan(true);
            }
        });
    }

    private void openSystemPicker() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        if (Build.VERSION.SDK_INT >= 19) {
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "application/pdf", "application/msword",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
        }
        if (Build.VERSION.SDK_INT >= 18) {
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, Lang.t(this, "Select images / PDFs / documents", "Pilih gambar / PDF / dokumen")), REQ_SYSTEM_PICK);
        } catch (Exception e) {
            Toast.makeText(this, Lang.t(this, "No file picker app available", "Tidak ada aplikasi pemilih file"), Toast.LENGTH_LONG).show();
        }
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
            scopeLabel.setText(Lang.t(this, "Searching in all folders", "Mencari di semua folder"));
            scopeClear.setVisibility(View.GONE);
        } else {
            scopeLabel.setText(Lang.t(this, "Folder: ", "Folder: ") + scope.getAbsolutePath() + Lang.t(this, "  (+ subfolders)", "  (+ subfolder)"));
            scopeClear.setVisibility(View.VISIBLE);
        }
    }

    private void scan(final boolean deep) {
        final int my = ++scanToken;
        final File sc = scope;
        progress.setVisibility(View.VISIBLE);
        if (deep) Toast.makeText(this, Lang.t(this, "Scanning entire storage…", "Memindai seluruh penyimpanan…"), Toast.LENGTH_SHORT).show();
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
        labels.add((scope == null
                ? Lang.t(this, "All folders", "Semua folder")
                : Lang.t(this, "This folder + subfolders", "Folder ini + subfolder")) + "  (" + all.size() + ")");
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
        String q = searchBox == null ? "" : searchBox.query();
        shown.clear();
        int mask = filterBar.mask();
        for (MediaItem m : all) {
            if ((key.isEmpty() || m.folder.equals(key))
                    && (m.kind & mask) != 0
                    && SearchBox.matches(m.name, q)) {
                shown.add(m);
            }
        }
        adapter.notifyDataSetChanged();
        String qRaw = searchBox == null ? "" : searchBox.rawText();
        if (!qRaw.isEmpty() && !all.isEmpty()) {
            empty.setText(Lang.t(this,
                    "No files match \"" + qRaw + "\".",
                    "Tidak ada file yang cocok dengan \"" + qRaw + "\"."));
        } else {
            empty.setText(Lang.t(this,
                    "No files found.\nTry changing the filter / folder above" + (scope == null ? " or tap \"Rescan storage\"." : "."),
                    "Tidak ada file ditemukan.\nCoba ubah filter / folder di atas" + (scope == null ? " atau menu \"Pindai ulang penyimpanan\"." : ".")));
        }
        empty.setVisibility(shown.isEmpty() && progress.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);
    }

    private void updateButton() {
        int n = adapter.selected.size();
        addBtn.setEnabled(n > 0);
        int fg = n > 0 ? Color.WHITE : UiStyle.NEUTRAL_FG;
        addBtn.setTextColor(fg);
        if (n == 0) {
            UiStyle.setBtnContent(this, addBtn,
                    Lang.t(this, "Select images / PDFs / documents", "Pilih gambar / PDF / dokumen"),
                    R.drawable.ic_file_search, fg, 18);
        } else {
            UiStyle.setBtnContent(this, addBtn,
                    openMode
                            ? Lang.t(this, "Open " + n + " items", "Buka " + n + " item")
                            : Lang.t(this, "Add " + n + " items to album", "Tambahkan " + n + " item ke album"),
                    openMode ? R.drawable.ic_open : R.drawable.ic_add, fg, 18);
        }
        if (toAlbumBtn != null) {
            toAlbumBtn.setEnabled(n > 0);
            toAlbumBtn.setTextColor(fg);
            UiStyle.setBtnContent(this, toAlbumBtn,
                    Lang.t(this, "To album", "Ke album"),
                    R.drawable.ic_album, fg, 18);
        }
    }

    private void addSelectedToAlbum() {
        List<MediaItem> sel = chosen();
        if (sel.isEmpty()) {
            Toast.makeText(this, Lang.t(this, "No files selected yet", "Belum ada file yang dipilih"), Toast.LENGTH_SHORT).show();
            return;
        }
        AlbumUi.addToAlbum(this, sel, new Runnable() {
            @Override
            public void run() {
                clearSelection();
            }
        });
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
            Session.set(chosen, Lang.t(this, "Selected files", "File terpilih"));
            Intent v = new Intent(this, ViewerActivity.class);
            v.putExtra(ViewerActivity.EXTRA_START, 0);
            startActivity(v);
        } else {
            int added = AlbumStore.get(this).addItems(albumId, chosen);
            Toast.makeText(this, added + " " + Lang.t(this, "items added", "item ditambahkan"), Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void onRotateClicked() {
        List<MediaItem> sel = chosen();
        if (!sel.isEmpty()) {
            if (rotateMode) setRotateMode(false);
            RotateUi.show(this, sel, -1, new Runnable() {
                @Override
                public void run() {
                    adapter.notifyDataSetChanged();
                }
            });
            return;
        }
        setRotateMode(!rotateMode);
        if (rotateMode) {
            Toast.makeText(this, Lang.t(this,
                    "Tap any image or PDF to rotate permanently (or select files first).",
                    "Ketuk gambar atau PDF untuk diputar permanen (atau pilih file dulu)."),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void setRotateMode(boolean on) {
        rotateMode = on;
        if (rotateBtn != null) {
            UiStyle.setBg(rotateBtn, UiStyle.pillBg(this,
                    rotateMode ? UiStyle.EMERALD : UiStyle.BLUE_SOFT, 0, 10));
            rotateBtn.setTextColor(rotateMode ? Color.WHITE : UiStyle.BLUE);
            UiStyle.setBtnContent(this, rotateBtn,
                    rotateMode ? Lang.t(this, "Done", "Selesai putar") : Lang.t(this, "Rotate", "Putar"),
                    rotateMode ? R.drawable.ic_check : R.drawable.ic_rotate,
                    rotateMode ? Color.WHITE : UiStyle.BLUE, 17);
        }
    }

    @Override
    public void onClick(int pos) {
        MediaItem it = shown.get(pos);
        if (rotateMode) {
            RotateUi.show(this, Collections.singletonList(it), -1, new Runnable() {
                @Override
                public void run() {
                    adapter.notifyDataSetChanged();
                }
            });
            return;
        }
        if (!adapter.selected.remove(it.uri)) adapter.selected.add(it.uri);
        adapter.notifyItemChanged(pos);
        updateButton();
    }

    @Override
    public void onLongClick(int pos) {
        // long press = preview the item full screen
        List<MediaItem> one = new ArrayList<>();
        one.add(shown.get(pos));
        Session.set(one, Lang.t(this, "Preview", "Pratinjau"));
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra(ViewerActivity.EXTRA_START, 0);
        startActivity(i);
    }

    @Override
    public void onDoubleTap(int pos) {
        if (!openMode || pos < 0 || pos >= shown.size()) return;
        AlbumUi.addToAlbum(this, Collections.singletonList(shown.get(pos)), null);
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
            ClipData cd = Build.VERSION.SDK_INT >= 16 ? data.getClipData() : null;
            if (cd != null) {
                for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            List<MediaItem> items = new ArrayList<>();
            for (Uri u : uris) if (u != null) items.add(MediaItem.fromUri(this, u));
            if (items.isEmpty()) return;
            Collections.sort(items, MediaItem.BY_NAME);
            Session.set(items, Lang.t(this, "Selected files", "File terpilih"));
            Intent v = new Intent(this, ViewerActivity.class);
            v.putExtra(ViewerActivity.EXTRA_START, 0);
            startActivity(v);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, Lang.t(this, "Select all visible", "Pilih semua yang tampil"))
                .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_select_all, Color.WHITE, 22))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, 2, 1, Lang.t(this, "Clear selection", "Kosongkan pilihan"))
                .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_clear_all, UiStyle.DANGER, 20))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.add(0, 3, 2, Lang.t(this, "Rescan storage", "Pindai ulang penyimpanan"))
                .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_refresh, UiStyle.BLUE, 20))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.add(0, 6, 3, Lang.t(this, "Rotate…", "Putar…"))
                .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_rotate, UiStyle.BLUE, 20))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        if (openMode) {
            menu.add(0, 5, 4, Lang.t(this, "Add selected to album…", "Tambah terpilih ke album…"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_album, UiStyle.PURPLE, 20))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.add(0, 4, 5, Lang.t(this, "System file picker…", "Pemilih file sistem…"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_open, UiStyle.PURPLE, 20))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem mi) {
        switch (mi.getItemId()) {
            case 1:
                selectAllShown();
                return true;
            case 2:
                clearSelection();
                return true;
            case 3:
                rescanStorage();
                return true;
            case 4:
                openSystemPicker();
                return true;
            case 5:
                addSelectedToAlbum();
                return true;
            case 6:
                onRotateClicked();
                return true;
            default:
                return super.onOptionsItemSelected(mi);
        }
    }

    @Override
    public void onBackPressed() {
        if (rotateMode) {
            setRotateMode(false);
            return;
        }
        super.onBackPressed();
    }
}
