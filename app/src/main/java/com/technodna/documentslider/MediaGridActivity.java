package com.technodna.documentslider;

import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.ActionMode;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Thumbnail grid. Two modes:
 * FOLDER - contents of one folder, sorted by name.
 * ALBUM  - items of an album in their manual order; can be re-ordered by drag or by "move to position".
 */
public class MediaGridActivity extends BaseActivity implements MediaAdapter.Listener {
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_ALBUM_ID = "album_id";
    public static final String MODE_FOLDER = "folder";
    public static final String MODE_ALBUM = "album";

    private boolean albumMode;
    private File folder;
    private String albumId;
    private boolean sortDesc;
    private boolean reorderMode;
    private boolean markMode;
    private boolean rotateMode;

    private final List<MediaItem> items = new ArrayList<>();
    private List<MediaItem> allItems = new ArrayList<>();
    private FilterBar filterBar;
    private SearchBox searchBox;
    private MediaAdapter adapter;
    private RecyclerView rv;
    private TextView empty;
    private ProgressBar progress;
    private ActionMode actionMode;
    private ItemTouchHelper touchHelper;
    private Button reorderBtn, markBtn, rotateAlbumBtn, rotateFolderBtn, sortBtn, selToAlbumBtn;
    private int loadToken;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        albumMode = MODE_ALBUM.equals(getIntent().getStringExtra(EXTRA_MODE));
        if (albumMode) {
            albumId = getIntent().getStringExtra(EXTRA_ALBUM_ID);
        } else {
            String p = getIntent().getStringExtra(EXTRA_PATH);
            folder = p == null ? null : new File(p);
        }

        FrameLayout root = new FrameLayout(this);
        rv = new RecyclerView(this);
        int span = Math.max(2, getResources().getDisplayMetrics().widthPixels / dp(130));
        rv.setLayoutManager(new GridLayoutManager(this, span));
        rv.setPadding(dp(2), dp(2), dp(2), dp(2));
        rv.setClipToPadding(false);
        adapter = new MediaAdapter(items, 360, this);
        adapter.showNumbers = albumMode;
        adapter.enableDoubleTap = !albumMode;
        rv.setAdapter(adapter);
        root.addView(rv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        empty = new TextView(this);
        empty.setTextColor(Color.GRAY);
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));
        empty.setVisibility(View.GONE);
        root.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(48), dp(48));
        plp.gravity = android.view.Gravity.CENTER;
        root.addView(progress, plp);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setFocusableInTouchMode(true);
        wrap.requestFocus();

        if (albumMode) {
            wrap.addView(buildAlbumQuickBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            // folder browsing: type filter (Gambar / PDF / Dokumen) + quick actions above the grid
            filterBar = new FilterBar(this, new FilterBar.OnChange() {
                @Override
                public void onFilterChanged(int mask) {
                    refilter();
                }
            });
            wrap.addView(filterBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.addView(buildFolderQuickBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        searchBox = new SearchBox(this, Lang.t(this, "Search file name…", "Cari nama file…"),
                new SearchBox.OnChange() {
                    @Override
                    public void onQueryChanged(String query) {
                        refilter();
                    }
                });
        wrap.addView(searchBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        View div = new View(this);
        div.setBackgroundColor(UiStyle.BORDER_LIGHT);
        wrap.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        wrap.addView(root, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (!albumMode) {
            selToAlbumBtn = UiStyle.styledBtn(this,
                    Lang.t(this, "Add to album…", "Tambahkan ke album…"),
                    R.drawable.ic_album, UiStyle.PURPLE, Color.WHITE, 0);
            selToAlbumBtn.setGravity(android.view.Gravity.CENTER);
            selToAlbumBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
            selToAlbumBtn.setVisibility(View.GONE);
            selToAlbumBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<MediaItem> sel = selectedItems();
                    if (sel.isEmpty()) return;
                    AlbumUi.addToAlbum(MediaGridActivity.this, sel, new Runnable() {
                        @Override
                        public void run() {
                            if (actionMode != null) actionMode.finish();
                        }
                    });
                }
            });
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sblp.setMargins(dp(10), dp(8), dp(10), dp(10));
            wrap.addView(selToAlbumBtn, sblp);
        }

        setContentView(wrap);

        if (albumMode) setupDrag();
        updateTitle();
    }

    private View buildAlbumQuickBar() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setBackgroundColor(Color.WHITE);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));

        Button addBtn = UiStyle.styledBtn(this, Lang.t(this, "Add media", "Tambah media"), R.drawable.ic_add, UiStyle.PRIMARY, Color.WHITE, 0);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAddMedia();
            }
        });
        row.addView(addBtn, pillLp());

        Button photoBtn = UiStyle.styledBtn(this, Lang.t(this, "Photo", "Foto"), R.drawable.ic_camera, UiStyle.TEAL_SOFT, UiStyle.PRIMARY, 0);
        photoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                withStorage(new Runnable() {
                    @Override
                    public void run() {
                        Intent i = new Intent(MediaGridActivity.this, DocumentScanActivity.class);
                        i.putExtra(DocumentScanActivity.EXTRA_ALBUM_ID, albumId);
                        startActivity(i);
                    }
                });
            }
        });
        row.addView(photoBtn, pillLp());

        reorderBtn = UiStyle.styledBtn(this, Lang.t(this, "Reorder", "Atur urutan"), R.drawable.ic_reorder, UiStyle.AMBER_SOFT, UiStyle.AMBER_DARK, 0);
        reorderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleReorderMode();
            }
        });
        row.addView(reorderBtn, pillLp());

        markBtn = UiStyle.styledBtn(this, Lang.t(this, "Mark", "Tandai"), R.drawable.ic_label, UiStyle.PURPLE_SOFT, UiStyle.PURPLE, 0);
        markBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleMarkMode();
            }
        });
        row.addView(markBtn, pillLp());

        rotateAlbumBtn = UiStyle.styledBtn(this, Lang.t(this, "Rotate", "Putar"), R.drawable.ic_rotate, UiStyle.BLUE_SOFT, UiStyle.BLUE, 0);
        rotateAlbumBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleRotateMode();
            }
        });
        row.addView(rotateAlbumBtn, pillLp());

        Button renameBtn = UiStyle.styledBtn(this, Lang.t(this, "Rename", "Ganti nama"), R.drawable.ic_edit, UiStyle.BLUE_SOFT, UiStyle.BLUE, 0);
        renameBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renameAlbum();
            }
        });
        row.addView(renameBtn, pillLp());

        Button delBtn = UiStyle.styledBtn(this, Lang.t(this, "Delete album", "Hapus album"), R.drawable.ic_delete, UiStyle.DANGER_SOFT, UiStyle.DANGER, 0);
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                deleteAlbum();
            }
        });
        row.addView(delBtn, pillLp());

        hsv.addView(row);
        return hsv;
    }

    private View buildFolderQuickBar() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setBackgroundColor(Color.WHITE);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(10), dp(2), dp(10), dp(8));

        sortBtn = UiStyle.styledBtn(this, Lang.t(this, "Sort A–Z", "Urutan A–Z"), R.drawable.ic_sort, UiStyle.BLUE_SOFT, UiStyle.BLUE, 0);
        sortBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSort();
            }
        });
        row.addView(sortBtn, pillLp());

        Button selBtn = UiStyle.styledBtn(this, Lang.t(this, "Select", "Pilih"), R.drawable.ic_select_all, UiStyle.TEAL_SOFT, UiStyle.PRIMARY, 0);
        selBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (rotateMode) toggleRotateMode();
                if (!adapter.selectMode) startSelection();
            }
        });
        row.addView(selBtn, pillLp());

        rotateFolderBtn = UiStyle.styledBtn(this, Lang.t(this, "Rotate", "Putar"), R.drawable.ic_rotate, UiStyle.BLUE_SOFT, UiStyle.BLUE, 0);
        rotateFolderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleRotateMode();
            }
        });
        row.addView(rotateFolderBtn, pillLp());

        Button toAlbumBtn = UiStyle.styledBtn(this, Lang.t(this, "All to album", "Semua ke album"), R.drawable.ic_album, UiStyle.PURPLE_SOFT, UiStyle.PURPLE, 0);
        toAlbumBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addAllToAlbum();
            }
        });
        row.addView(toAlbumBtn, pillLp());

        hsv.addView(row);
        return hsv;
    }

    private LinearLayout.LayoutParams pillLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        return lp;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (reorderMode) return; // don't disturb an ongoing re-order
        load();
    }

    private void updateTitle() {
        if (albumMode) {
            AlbumStore.Album a = AlbumStore.get(this).find(albumId);
            String n = a == null ? Lang.t(this, "Album", "Album") : a.name;
            setTitle(reorderMode ? n + Lang.t(this, "  — reorder mode", "  — mode urut")
                    : markMode ? n + Lang.t(this, "  — mark mode", "  — mode tandai")
                    : rotateMode ? n + Lang.t(this, "  — rotate mode", "  — mode putar") : n);
        } else {
            String base = folder == null ? Lang.t(this, "Folder", "Folder")
                    : (folder.getName().isEmpty() ? folder.getPath() : folder.getName());
            setTitle(rotateMode ? base + Lang.t(this, "  — rotate mode", "  — mode putar") : base);
        }
    }

    private void load() {
        final int my = ++loadToken;
        progress.setVisibility(View.VISIBLE);
        if (albumMode) {
            AlbumStore.Album a = AlbumStore.get(this).find(albumId);
            if (a == null) {
                finish();
                return;
            }
            allItems = new ArrayList<>(a.items);
            refilter();
            updateTitle();
            return;
        }
        Bg.call(new Callable<List<MediaItem>>() {
            @Override
            public List<MediaItem> call() {
                return folder == null ? new ArrayList<MediaItem>() : MediaScanner.listFolder(folder);
            }
        }, new Bg.Callback<List<MediaItem>>() {
            @Override
            public void done(List<MediaItem> r) {
                if (my != loadToken) return;
                allItems = r == null ? new ArrayList<MediaItem>() : r;
                refilter();
            }
        });
    }

    /** Applies the active type filter (folder mode), search query, and sort direction. */
    private void refilter() {
        String q = searchBox == null ? "" : searchBox.query();
        List<MediaItem> base = albumMode ? allItems : FilterBar.apply(allItems, filterBar.mask());
        List<MediaItem> f = new ArrayList<>();
        for (MediaItem m : base) {
            String hay = albumMode && !m.mark.isEmpty() ? (m.name + " " + m.mark) : m.name;
            if (SearchBox.matches(hay, q)) f.add(m);
        }
        if (!albumMode && sortDesc) Collections.reverse(f);
        adapter.showNumbers = albumMode && q.isEmpty();
        applyItems(f);
    }

    private void applyItems(List<MediaItem> list) {
        items.clear();
        items.addAll(list);
        // drop selections that no longer exist in the underlying list
        Set<String> alive = new HashSet<>();
        for (MediaItem m : allItems) alive.add(m.uri);
        adapter.selected.retainAll(alive);
        adapter.notifyDataSetChanged();
        progress.setVisibility(View.GONE);
        String qRaw = searchBox == null ? "" : searchBox.rawText();
        if (items.isEmpty()) {
            if (!qRaw.isEmpty() && !allItems.isEmpty()) {
                empty.setText(Lang.t(this,
                        "No files match \"" + qRaw + "\".",
                        "Tidak ada file yang cocok dengan \"" + qRaw + "\"."));
            } else {
                empty.setText(albumMode
                        ? Lang.t(this,
                        "Album is empty.\nTap \"Add media\" to add files.",
                        "Album masih kosong.\nPilih menu \"Tambah media\" untuk mengisinya.")
                        : allItems.isEmpty()
                        ? Lang.t(this,
                        "No images, PDFs, or Word documents in this folder.",
                        "Tidak ada gambar, PDF, atau dokumen Word di folder ini.")
                        : Lang.t(this,
                        "No files match the filter.\nEnable Images / PDF / Documents above.",
                        "Tidak ada file yang cocok dengan filter.\nAktifkan Gambar / PDF / Dokumen di atas."));
            }
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
        if (!albumMode) {
            String b = titleBase();
            setTitle(rotateMode ? b + Lang.t(this, "  — rotate mode", "  — mode putar") : (b + "  (" + items.size() + ")"));
        }
    }

    private String titleBase() {
        return folder == null ? Lang.t(this, "Folder", "Folder")
                : (folder.getName().isEmpty() ? folder.getPath() : folder.getName());
    }

    // ---------------------------------------------------------------- clicks

    @Override
    public void onClick(int pos) {
        MediaItem it = items.get(pos);
        if (reorderMode) {
            moveDialog(pos);
        } else if (markMode) {
            askMark(Collections.singletonList(it), null);
        } else if (rotateMode) {
            RotateUi.show(this, Collections.singletonList(it), -1, new Runnable() {
                @Override
                public void run() {
                    adapter.notifyDataSetChanged();
                }
            });
        } else if (adapter.selectMode) {
            toggle(it);
        } else {
            Session.set(items, albumMode ? "Album" : titleBase());
            Intent i = new Intent(this, ViewerActivity.class);
            i.putExtra(ViewerActivity.EXTRA_START, pos);
            startActivity(i);
        }
    }

    @Override
    public void onLongClick(int pos) {
        if (reorderMode) return; // long press = drag
        if (markMode) toggleMarkMode();
        if (rotateMode) toggleRotateMode();
        if (!adapter.selectMode) startSelection();
        toggle(items.get(pos));
    }

    @Override
    public void onDoubleTap(int pos) {
        if (albumMode || reorderMode || rotateMode || pos < 0 || pos >= items.size()) return;
        AlbumUi.addToAlbum(this, Collections.singletonList(items.get(pos)), null);
    }

    private void toggle(MediaItem it) {
        if (!adapter.selected.remove(it.uri)) adapter.selected.add(it.uri);
        adapter.notifyDataSetChanged();
        if (actionMode != null) {
            actionMode.setTitle(adapter.selected.size() + " " + Lang.t(this, "selected", "dipilih"));
        }
        updateSelectBottomBtn();
    }

    private void updateSelectBottomBtn() {
        if (selToAlbumBtn == null) return;
        if (!adapter.selectMode || albumMode) {
            selToAlbumBtn.setVisibility(View.GONE);
            return;
        }
        int n = adapter.selected.size();
        selToAlbumBtn.setVisibility(View.VISIBLE);
        selToAlbumBtn.setEnabled(n > 0);
        int fg = n > 0 ? Color.WHITE : UiStyle.NEUTRAL_FG;
        selToAlbumBtn.setTextColor(fg);
        UiStyle.setBtnContent(this, selToAlbumBtn,
                n > 0 ? Lang.t(this, "Add " + n + " items to album…", "Tambahkan " + n + " item ke album…")
                        : Lang.t(this, "Select items to add to album", "Pilih item untuk dimasukkan ke album"),
                R.drawable.ic_album, fg, 18);
    }

    // ---------------------------------------------------------------- selection

    private void startSelection() {
        adapter.selectMode = true;
        actionMode = startSupportActionMode(new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode m, Menu menu) {
                menu.add(0, 1, 0, albumMode ? Lang.t(MediaGridActivity.this, "Remove", "Keluarkan")
                                : Lang.t(MediaGridActivity.this, "To album", "Ke album"))
                        .setIcon(UiStyle.tintedIcon(MediaGridActivity.this,
                                albumMode ? R.drawable.ic_delete : R.drawable.ic_album, Color.WHITE, 22))
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                if (albumMode) {
                    menu.add(0, 3, 1, Lang.t(MediaGridActivity.this, "Mark", "Tandai"))
                            .setIcon(UiStyle.tintedIcon(MediaGridActivity.this, R.drawable.ic_label, Color.WHITE, 22))
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                }
                menu.add(0, 4, 2, Lang.t(MediaGridActivity.this, "Rotate", "Putar"))
                        .setIcon(UiStyle.tintedIcon(MediaGridActivity.this, R.drawable.ic_rotate, Color.WHITE, 22))
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                menu.add(0, 2, 3, Lang.t(MediaGridActivity.this, "Select all", "Pilih semua"))
                        .setIcon(UiStyle.tintedIcon(MediaGridActivity.this, R.drawable.ic_select_all, Color.WHITE, 22))
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode m, Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(ActionMode m, MenuItem mi) {
                if (mi.getItemId() == 2) {
                    for (MediaItem it : items) adapter.selected.add(it.uri);
                    adapter.notifyDataSetChanged();
                    m.setTitle(adapter.selected.size() + " " + Lang.t(MediaGridActivity.this, "selected", "dipilih"));
                    updateSelectBottomBtn();
                } else if (mi.getItemId() == 4) {
                    if (adapter.selected.isEmpty()) {
                        Toast.makeText(MediaGridActivity.this,
                                Lang.t(MediaGridActivity.this, "Nothing selected yet", "Belum ada yang dipilih"),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        RotateUi.show(MediaGridActivity.this, selectedItems(), -1, new Runnable() {
                            @Override
                            public void run() {
                                adapter.notifyDataSetChanged();
                                if (actionMode != null) actionMode.finish();
                            }
                        });
                    }
                } else if (mi.getItemId() == 3 && albumMode) {
                    if (adapter.selected.isEmpty()) {
                        Toast.makeText(MediaGridActivity.this,
                                Lang.t(MediaGridActivity.this, "Nothing selected yet", "Belum ada yang dipilih"),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        askMark(selectedItems(), new Runnable() {
                            @Override
                            public void run() {
                                if (actionMode != null) actionMode.finish();
                            }
                        });
                    }
                } else if (mi.getItemId() == 1) {
                    if (adapter.selected.isEmpty()) {
                        Toast.makeText(MediaGridActivity.this,
                                Lang.t(MediaGridActivity.this, "Nothing selected yet", "Belum ada yang dipilih"),
                                Toast.LENGTH_SHORT).show();
                    } else if (albumMode) {
                        removeSelected();
                    } else {
                        AlbumUi.addToAlbum(MediaGridActivity.this, selectedItems(), new Runnable() {
                            @Override
                            public void run() {
                                if (actionMode != null) actionMode.finish();
                            }
                        });
                    }
                }
                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode m) {
                actionMode = null;
                adapter.selectMode = false;
                adapter.selected.clear();
                adapter.notifyDataSetChanged();
                updateSelectBottomBtn();
            }
        });
        if (actionMode != null) actionMode.setTitle("0 " + Lang.t(this, "selected", "dipilih"));
        updateSelectBottomBtn();
    }

    private List<MediaItem> selectedItems() {
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : allItems) if (adapter.selected.contains(m.uri)) out.add(m);
        return out;
    }

    private void removeSelected() {
        final int n = adapter.selected.size();
        new AlertDialog.Builder(this)
                .setMessage(Lang.t(this,
                        "Remove " + n + " items from album? (Original files are not deleted)",
                        "Keluarkan " + n + " item dari album? (File asli tidak dihapus)"))
                .setPositiveButton(Lang.t(this, "Remove", "Keluarkan"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        List<MediaItem> keep = new ArrayList<>();
                        for (MediaItem m : allItems) if (!adapter.selected.contains(m.uri)) keep.add(m);
                        AlbumStore.get(MediaGridActivity.this).setItems(albumId, keep);
                        if (actionMode != null) actionMode.finish();
                        load();
                    }
                })
                .setNegativeButton(Lang.t(this, "Cancel", "Batal"), null)
                .show();
    }

    // ---------------------------------------------------------------- album re-ordering

    private void setupDrag() {
        touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN | ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT, 0) {
            @Override
            public boolean isLongPressDragEnabled() {
                return reorderMode;
            }

            @Override
            public boolean onMove(RecyclerView r, RecyclerView.ViewHolder from, RecyclerView.ViewHolder to) {
                int a = from.getAdapterPosition(), b = to.getAdapterPosition();
                if (a < 0 || b < 0) return false;
                MediaItem m = items.remove(a);
                items.add(b, m);
                adapter.notifyItemMoved(a, b);
                return true;
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder vh, int dir) {
            }

            @Override
            public void clearView(RecyclerView r, RecyclerView.ViewHolder vh) {
                super.clearView(r, vh);
                saveOrder(); // dropped: persist and refresh the numbers
            }
        });
        touchHelper.attachToRecyclerView(rv);
    }

    private void saveOrder() {
        allItems = new ArrayList<>(items);
        AlbumStore.get(this).setItems(albumId, items);
        adapter.notifyDataSetChanged();
    }

    private void moveDialog(final int pos) {
        final int last = items.size() - 1;
        new AlertDialog.Builder(this)
                .setTitle("#" + (pos + 1) + "  " + items.get(pos).name)
                .setItems(new String[]{
                        Lang.t(this, "Move to start", "Pindah ke awal"),
                        Lang.t(this, "Move to end", "Pindah ke akhir"),
                        Lang.t(this, "Move up one", "Naik satu"),
                        Lang.t(this, "Move down one", "Turun satu"),
                        Lang.t(this, "Move to number…", "Pindah ke nomor…")
                }, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        switch (which) {
                            case 0:
                                moveTo(pos, 0);
                                break;
                            case 1:
                                moveTo(pos, last);
                                break;
                            case 2:
                                moveTo(pos, Math.max(0, pos - 1));
                                break;
                            case 3:
                                moveTo(pos, Math.min(last, pos + 1));
                                break;
                            default:
                                askPosition(pos);
                        }
                    }
                })
                .show();
    }

    private void askPosition(final int pos) {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setHint("1 - " + items.size());
        new AlertDialog.Builder(this)
                .setTitle(Lang.t(this, "Move to number", "Pindah ke nomor"))
                .setView(et)
                .setPositiveButton(Lang.t(this, "Move", "Pindah"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            int n = Integer.parseInt(et.getText().toString().trim());
                            moveTo(pos, Math.max(0, Math.min(items.size() - 1, n - 1)));
                        } catch (NumberFormatException e) {
                            Toast.makeText(MediaGridActivity.this, Lang.t(MediaGridActivity.this, "Invalid number", "Nomor tidak valid"), Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(Lang.t(this, "Cancel", "Batal"), null)
                .show();
    }

    private void moveTo(int from, int to) {
        if (from == to) return;
        MediaItem m = items.remove(from);
        items.add(to, m);
        saveOrder();
        rv.scrollToPosition(to);
    }

    // ---------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (albumMode) {
            menu.add(0, 10, 0, Lang.t(this, "Add media", "Tambah media"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_add, Color.WHITE, 22))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, 11, 1, Lang.t(this, "Reorder", "Atur urutan"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_reorder, Color.WHITE, 22))
                    .setCheckable(true).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, 14, 2, Lang.t(this, "Mark items", "Tandai item"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_label, UiStyle.AMBER, 20))
                    .setCheckable(true).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.add(0, 15, 3, Lang.t(this, "Rotate items", "Putar item"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_rotate, UiStyle.BLUE, 20))
                    .setCheckable(true).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.add(0, 12, 4, Lang.t(this, "Rename", "Ganti nama"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_edit, UiStyle.BLUE, 20))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.add(0, 13, 5, Lang.t(this, "Delete album", "Hapus album"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_delete, UiStyle.DANGER, 20))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        } else {
            menu.add(0, 20, 0, Lang.t(this, "Sort A–Z / Z–A", "Urutan A–Z / Z–A"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_sort, Color.WHITE, 22))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, 15, 1, Lang.t(this, "Rotate items", "Putar item"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_rotate, UiStyle.BLUE, 20))
                    .setCheckable(true).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.add(0, 21, 2, Lang.t(this, "Add all to album", "Tambah semua ke album"))
                    .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_album, UiStyle.PURPLE, 20))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        }
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem m = menu.findItem(11);
        if (m != null) m.setChecked(reorderMode);
        MenuItem mm = menu.findItem(14);
        if (mm != null) mm.setChecked(markMode);
        MenuItem mr = menu.findItem(15);
        if (mr != null) mr.setChecked(rotateMode);
        return super.onPrepareOptionsMenu(menu);
    }

    private void openAddMedia() {
        Intent i = new Intent(this, PickerActivity.class);
        i.putExtra(PickerActivity.EXTRA_ALBUM_ID, albumId);
        startActivity(i);
    }

    private void toggleReorderMode() {
        reorderMode = !reorderMode;
        if (reorderMode) {
            if (markMode) toggleMarkMode();
            if (rotateMode) toggleRotateMode();
            if (searchBox != null) {
                searchBox.clear(true);
                searchBox.setVisibility(View.GONE);
            }
            if (actionMode != null) actionMode.finish();
            Toast.makeText(this, Lang.t(this,
                    "Long-press and drag an item to move. Tap an item for move options.",
                    "Tahan lalu geser item untuk memindah. Ketuk item untuk pilihan pindah."),
                    Toast.LENGTH_LONG).show();
        } else if (searchBox != null) {
            searchBox.setVisibility(View.VISIBLE);
        }
        if (reorderBtn != null) {
            UiStyle.setBg(reorderBtn, UiStyle.pillBg(this,
                    reorderMode ? UiStyle.EMERALD : UiStyle.AMBER_SOFT, 0, 10));
            reorderBtn.setTextColor(reorderMode ? Color.WHITE : UiStyle.AMBER_DARK);
            UiStyle.setBtnContent(this, reorderBtn,
                    reorderMode ? Lang.t(this, "Done", "Selesai urut") : Lang.t(this, "Reorder", "Atur urutan"),
                    reorderMode ? R.drawable.ic_check : R.drawable.ic_reorder,
                    reorderMode ? Color.WHITE : UiStyle.AMBER_DARK, 17);
        }
        updateTitle();
        invalidateOptionsMenu();
    }

    private void toggleMarkMode() {
        markMode = !markMode;
        if (markMode) {
            if (reorderMode) toggleReorderMode();
            if (rotateMode) toggleRotateMode();
            if (actionMode != null) actionMode.finish();
            Toast.makeText(this, Lang.t(this,
                    "Tap any thumbnail to add or edit its text mark.",
                    "Ketuk thumbnail mana saja untuk tambah atau ubah tanda teks."),
                    Toast.LENGTH_LONG).show();
        }
        if (markBtn != null) {
            UiStyle.setBg(markBtn, UiStyle.pillBg(this,
                    markMode ? UiStyle.EMERALD : UiStyle.PURPLE_SOFT, 0, 10));
            markBtn.setTextColor(markMode ? Color.WHITE : UiStyle.PURPLE);
            UiStyle.setBtnContent(this, markBtn,
                    markMode ? Lang.t(this, "Done", "Selesai tandai") : Lang.t(this, "Mark", "Tandai"),
                    markMode ? R.drawable.ic_check : R.drawable.ic_label,
                    markMode ? Color.WHITE : UiStyle.PURPLE, 17);
        }
        updateTitle();
        invalidateOptionsMenu();
    }

    private void toggleRotateMode() {
        rotateMode = !rotateMode;
        if (rotateMode) {
            if (reorderMode) toggleReorderMode();
            if (markMode) toggleMarkMode();
            if (actionMode != null) actionMode.finish();
            Toast.makeText(this, Lang.t(this,
                    "Tap any image or PDF to rotate permanently.",
                    "Ketuk gambar atau PDF untuk diputar permanen."),
                    Toast.LENGTH_LONG).show();
        }
        Button[] btns = {rotateAlbumBtn, rotateFolderBtn};
        for (Button b : btns) {
            if (b == null) continue;
            UiStyle.setBg(b, UiStyle.pillBg(this,
                    rotateMode ? UiStyle.EMERALD : UiStyle.BLUE_SOFT, 0, 10));
            b.setTextColor(rotateMode ? Color.WHITE : UiStyle.BLUE);
            UiStyle.setBtnContent(this, b,
                    rotateMode ? Lang.t(this, "Done", "Selesai putar") : Lang.t(this, "Rotate", "Putar"),
                    rotateMode ? R.drawable.ic_check : R.drawable.ic_rotate,
                    rotateMode ? Color.WHITE : UiStyle.BLUE, 17);
        }
        updateTitle();
        invalidateOptionsMenu();
    }

    private void askMark(final List<MediaItem> targets, final Runnable after) {
        if (targets == null || targets.isEmpty()) return;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(12), dp(20), dp(4));

        TextView info = new TextView(this);
        info.setTextSize(12.5f);
        info.setTextColor(0xFF475569);
        if (targets.size() == 1) {
            MediaItem it = targets.get(0);
            String folderInfo = it.folder.isEmpty() ? "" : ("\n" + Lang.t(this, "Folder: ", "Folder: ") + it.folder);
            info.setText(it.name + folderInfo);
        } else {
            info.setText(Lang.t(this,
                    "Apply the same mark to " + targets.size() + " selected items.",
                    "Terapkan tanda yang sama ke " + targets.size() + " item terpilih."));
        }
        info.setPadding(0, 0, 0, dp(10));
        panel.addView(info);

        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setHint(Lang.t(this, "Type mark (e.g. Pelog 6, Slendro 9, Solo)…",
                "Ketik tanda (mis. Pelog 6, Slendro 9, Solo)…"));
        String initial = targets.size() == 1 ? targets.get(0).mark : "";
        et.setText(initial);
        et.setSelection(et.getText().length());
        panel.addView(et);

        final Set<String> uris = new HashSet<>();
        boolean anyMarked = false;
        for (MediaItem m : targets) {
            uris.add(m.uri);
            if (!m.mark.isEmpty()) anyMarked = true;
        }

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(Lang.t(this, "Mark document", "Tandai dokumen"))
                .setView(panel)
                .setPositiveButton(Lang.t(this, "Save", "Simpan"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        AlbumStore.get(MediaGridActivity.this).setItemsMark(albumId, uris, et.getText().toString().trim());
                        load();
                        if (after != null) after.run();
                    }
                })
                .setNegativeButton(Lang.t(this, "Cancel", "Batal"), null);
        if (anyMarked) {
            b.setNeutralButton(Lang.t(this, "Clear mark", "Hapus tanda"), new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    AlbumStore.get(MediaGridActivity.this).setItemsMark(albumId, uris, "");
                    load();
                    if (after != null) after.run();
                }
            });
        }
        b.show();
    }

    private void renameAlbum() {
        final AlbumStore.Album a = AlbumStore.get(this).find(albumId);
        if (a != null) {
            AlbumUi.askName(this, Lang.t(this, "Rename album", "Ganti nama album"), a.name, new AlbumUi.NameCallback() {
                @Override
                public void onName(String name) {
                    AlbumStore.get(MediaGridActivity.this).rename(albumId, name);
                    updateTitle();
                }
            });
        }
    }

    private void deleteAlbum() {
        new AlertDialog.Builder(this)
                .setMessage(Lang.t(this,
                        "Delete this album? (Original files are not deleted)",
                        "Hapus album ini? (File asli tidak dihapus)"))
                .setPositiveButton(Lang.t(this, "Delete", "Hapus"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        AlbumStore.get(MediaGridActivity.this).delete(albumId);
                        finish();
                    }
                })
                .setNegativeButton(Lang.t(this, "Cancel", "Batal"), null)
                .show();
    }

    private void toggleSort() {
        sortDesc = !sortDesc;
        refilter();
        if (sortBtn != null) {
            UiStyle.setBtnContent(this, sortBtn,
                    sortDesc ? Lang.t(this, "Sort Z–A", "Urutan Z–A") : Lang.t(this, "Sort A–Z", "Urutan A–Z"),
                    R.drawable.ic_sort, UiStyle.BLUE, 17);
        }
        Toast.makeText(this,
                sortDesc ? Lang.t(this, "Sorted Z–A", "Urut Z–A") : Lang.t(this, "Sorted A–Z", "Urut A–Z"),
                Toast.LENGTH_SHORT).show();
    }

    private void addAllToAlbum() {
        if (!items.isEmpty()) AlbumUi.addToAlbum(this, new ArrayList<>(items), null);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem mi) {
        switch (mi.getItemId()) {
            case 10:
                openAddMedia();
                return true;
            case 11:
                toggleReorderMode();
                return true;
            case 12:
                renameAlbum();
                return true;
            case 13:
                deleteAlbum();
                return true;
            case 14:
                toggleMarkMode();
                return true;
            case 15:
                toggleRotateMode();
                return true;
            case 20:
                toggleSort();
                return true;
            case 21:
                addAllToAlbum();
                return true;
            default:
                return super.onOptionsItemSelected(mi);
        }
    }

    @Override
    public void onBackPressed() {
        if (reorderMode) {
            toggleReorderMode();
            return;
        }
        if (markMode) {
            toggleMarkMode();
            return;
        }
        if (rotateMode) {
            toggleRotateMode();
            return;
        }
        super.onBackPressed();
    }
}
