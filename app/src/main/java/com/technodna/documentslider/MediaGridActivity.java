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
import android.widget.EditText;
import android.widget.FrameLayout;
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

    private final List<MediaItem> items = new ArrayList<>();
    private List<MediaItem> allItems = new ArrayList<>();
    private FilterBar filterBar;
    private MediaAdapter adapter;
    private RecyclerView rv;
    private TextView empty;
    private ProgressBar progress;
    private ActionMode actionMode;
    private ItemTouchHelper touchHelper;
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

        if (albumMode) {
            setContentView(root);
        } else {
            // folder browsing: type filter (Gambar / PDF / Dokumen) above the grid
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            filterBar = new FilterBar(this, new FilterBar.OnChange() {
                @Override
                public void onFilterChanged(int mask) {
                    refilter();
                }
            });
            wrap.addView(filterBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.addView(root, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            setContentView(wrap);
        }

        if (albumMode) setupDrag();
        updateTitle();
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
            String n = a == null ? "Album" : a.name;
            setTitle(reorderMode ? n + "  — mode urut" : n);
        } else {
            setTitle(folder == null ? "Folder" : (folder.getName().isEmpty() ? folder.getPath() : folder.getName()));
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
            applyItems(new ArrayList<>(a.items));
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

    /** Folder mode: apply the type filter and sort direction to everything found in the folder. */
    private void refilter() {
        List<MediaItem> f = FilterBar.apply(allItems, filterBar.mask());
        if (sortDesc) Collections.reverse(f);
        applyItems(f);
    }

    private void applyItems(List<MediaItem> list) {
        items.clear();
        items.addAll(list);
        // drop selections that no longer exist
        Set<String> alive = new HashSet<>();
        for (MediaItem m : items) alive.add(m.uri);
        adapter.selected.retainAll(alive);
        adapter.notifyDataSetChanged();
        progress.setVisibility(View.GONE);
        if (items.isEmpty()) {
            empty.setText(albumMode
                    ? "Album masih kosong.\nPilih menu \"Tambah media\" untuk mengisinya."
                    : allItems.isEmpty() ? "Tidak ada gambar, PDF, atau dokumen Word di folder ini."
                    : "Tidak ada file yang cocok dengan filter.\nAktifkan Gambar / PDF / Dokumen di atas.");
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
        if (!albumMode) setTitle(titleBase() + "  (" + items.size() + ")");
    }

    private String titleBase() {
        return folder == null ? "Folder" : (folder.getName().isEmpty() ? folder.getPath() : folder.getName());
    }

    // ---------------------------------------------------------------- clicks

    @Override
    public void onClick(int pos) {
        MediaItem it = items.get(pos);
        if (reorderMode) {
            moveDialog(pos);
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
        if (!adapter.selectMode) startSelection();
        toggle(items.get(pos));
    }

    private void toggle(MediaItem it) {
        if (!adapter.selected.remove(it.uri)) adapter.selected.add(it.uri);
        adapter.notifyDataSetChanged();
        if (actionMode != null) {
            actionMode.setTitle(adapter.selected.size() + " dipilih");
        }
    }

    // ---------------------------------------------------------------- selection

    private void startSelection() {
        adapter.selectMode = true;
        actionMode = startSupportActionMode(new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode m, Menu menu) {
                menu.add(0, 1, 0, albumMode ? "Keluarkan" : "Ke album").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                menu.add(0, 2, 1, "Pilih semua").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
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
                    m.setTitle(adapter.selected.size() + " dipilih");
                } else if (mi.getItemId() == 1) {
                    if (adapter.selected.isEmpty()) {
                        Toast.makeText(MediaGridActivity.this, "Belum ada yang dipilih", Toast.LENGTH_SHORT).show();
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
            }
        });
        if (actionMode != null) actionMode.setTitle("0 dipilih");
    }

    private List<MediaItem> selectedItems() {
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : items) if (adapter.selected.contains(m.uri)) out.add(m);
        return out;
    }

    private void removeSelected() {
        final int n = adapter.selected.size();
        new AlertDialog.Builder(this)
                .setMessage("Keluarkan " + n + " item dari album? (File asli tidak dihapus)")
                .setPositiveButton("Keluarkan", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        List<MediaItem> keep = new ArrayList<>();
                        for (MediaItem m : items) if (!adapter.selected.contains(m.uri)) keep.add(m);
                        AlbumStore.get(MediaGridActivity.this).setItems(albumId, keep);
                        if (actionMode != null) actionMode.finish();
                        load();
                    }
                })
                .setNegativeButton("Batal", null)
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
        AlbumStore.get(this).setItems(albumId, items);
        adapter.notifyDataSetChanged();
    }

    private void moveDialog(final int pos) {
        final int last = items.size() - 1;
        new AlertDialog.Builder(this)
                .setTitle("#" + (pos + 1) + "  " + items.get(pos).name)
                .setItems(new String[]{"Pindah ke awal", "Pindah ke akhir", "Naik satu", "Turun satu",
                        "Pindah ke nomor…"}, new DialogInterface.OnClickListener() {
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
                .setTitle("Pindah ke nomor")
                .setView(et)
                .setPositiveButton("Pindah", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            int n = Integer.parseInt(et.getText().toString().trim());
                            moveTo(pos, Math.max(0, Math.min(items.size() - 1, n - 1)));
                        } catch (NumberFormatException e) {
                            Toast.makeText(MediaGridActivity.this, "Nomor tidak valid", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("Batal", null)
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
            menu.add(0, 10, 0, "Tambah media").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, 11, 1, "Atur urutan").setCheckable(true).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, 12, 2, "Ganti nama").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.add(0, 13, 3, "Hapus album").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        } else {
            menu.add(0, 20, 0, "Urutan A–Z / Z–A").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, 21, 1, "Tambah semua ke album").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        }
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem m = menu.findItem(11);
        if (m != null) m.setChecked(reorderMode);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem mi) {
        switch (mi.getItemId()) {
            case 10:
                Intent i = new Intent(this, PickerActivity.class);
                i.putExtra(PickerActivity.EXTRA_ALBUM_ID, albumId);
                startActivity(i);
                return true;
            case 11:
                reorderMode = !reorderMode;
                if (reorderMode) {
                    if (actionMode != null) actionMode.finish();
                    Toast.makeText(this, "Tahan lalu geser item untuk memindah. Ketuk item untuk pilihan pindah.",
                            Toast.LENGTH_LONG).show();
                }
                updateTitle();
                invalidateOptionsMenu();
                return true;
            case 12:
                final AlbumStore.Album a = AlbumStore.get(this).find(albumId);
                if (a != null) {
                    AlbumUi.askName(this, "Ganti nama album", a.name, new AlbumUi.NameCallback() {
                        @Override
                        public void onName(String name) {
                            AlbumStore.get(MediaGridActivity.this).rename(albumId, name);
                            updateTitle();
                        }
                    });
                }
                return true;
            case 13:
                new AlertDialog.Builder(this)
                        .setMessage("Hapus album ini? (File asli tidak dihapus)")
                        .setPositiveButton("Hapus", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                AlbumStore.get(MediaGridActivity.this).delete(albumId);
                                finish();
                            }
                        })
                        .setNegativeButton("Batal", null)
                        .show();
                return true;
            case 20:
                sortDesc = !sortDesc;
                refilter();
                Toast.makeText(this, sortDesc ? "Urut Z–A" : "Urut A–Z", Toast.LENGTH_SHORT).show();
                return true;
            case 21:
                if (!items.isEmpty()) AlbumUi.addToAlbum(this, new ArrayList<>(items), null);
                return true;
            default:
                return super.onOptionsItemSelected(mi);
        }
    }

    @Override
    public void onBackPressed() {
        if (reorderMode) {
            reorderMode = false;
            updateTitle();
            invalidateOptionsMenu();
            return;
        }
        super.onBackPressed();
    }
}
