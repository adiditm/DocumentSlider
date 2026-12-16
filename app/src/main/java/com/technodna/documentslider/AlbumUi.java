package com.technodna.documentslider;

import android.app.Activity;
import android.content.DialogInterface;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.List;

/** Shared album dialogs. */
public final class AlbumUi {
    private AlbumUi() {
    }

    public interface NameCallback {
        void onName(String name);
    }

    public static void askName(final Activity a, String title, String initial, final NameCallback cb) {
        final EditText et = new EditText(a);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        et.setText(initial);
        et.setSelection(et.getText().length());
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String n = et.getText().toString().trim();
                        if (n.isEmpty()) {
                            Toast.makeText(a, Lang.t(a, "Name cannot be empty", "Nama tidak boleh kosong"), Toast.LENGTH_SHORT).show();
                        } else {
                            cb.onName(n);
                        }
                    }
                })
                .setNegativeButton(Lang.t(a, "Cancel", "Batal"), null)
                .show();
    }

    /** Lets the user pick an existing album (or create one) and appends the items to it. */
    public static void addToAlbum(final Activity a, final List<MediaItem> items, final Runnable done) {
        final AlbumStore store = AlbumStore.get(a);
        final List<AlbumStore.Album> albums = store.all();
        String[] labels = new String[albums.size() + 1];
        labels[0] = Lang.t(a, "+ New album…", "+ Album baru…");
        for (int i = 0; i < albums.size(); i++) {
            labels[i + 1] = albums.get(i).name + "  (" + albums.get(i).items.size() + ")";
        }
        new AlertDialog.Builder(a)
                .setTitle(Lang.t(a, "Add " + items.size() + " items to album", "Tambah " + items.size() + " item ke album"))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            askName(a, Lang.t(a, "New album name", "Nama album baru"), "", new NameCallback() {
                                @Override
                                public void onName(String name) {
                                    AlbumStore.Album al = store.create(name);
                                    finish(a, store, al, items, done);
                                }
                            });
                        } else {
                            finish(a, store, albums.get(which - 1), items, done);
                        }
                    }
                })
                .setNegativeButton(Lang.t(a, "Cancel", "Batal"), null)
                .show();
    }

    private static void finish(Activity a, AlbumStore store, AlbumStore.Album al, List<MediaItem> items, Runnable done) {
        int added = store.addItems(al.id, items);
        int skipped = items.size() - added;
        String msg = Lang.t(a,
                added + " items added to \"" + al.name + "\"" + (skipped > 0 ? " (" + skipped + " already present)" : ""),
                added + " item ditambahkan ke \"" + al.name + "\"" + (skipped > 0 ? " (" + skipped + " sudah ada)" : ""));
        Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
        if (done != null) done.run();
    }
}
