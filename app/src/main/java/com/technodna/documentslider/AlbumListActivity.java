package com.technodna.documentslider;

import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;

public class AlbumListActivity extends BaseActivity {
    private final List<AlbumStore.Album> albums = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private final List<String> labels = new ArrayList<>();
    private TextView empty;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle(Lang.t(this, "Albums", "Album"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        Button add = UiStyle.styledBtn(this, Lang.t(this, "New album", "Album baru"), R.drawable.ic_add, UiStyle.PRIMARY, Color.WHITE, 0);
        add.setGravity(Gravity.CENTER);
        add.setPadding(dp(16), dp(12), dp(16), dp(12));
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AlbumUi.askName(AlbumListActivity.this, Lang.t(AlbumListActivity.this, "New album name", "Nama album baru"), "", new AlbumUi.NameCallback() {
                    @Override
                    public void onName(String name) {
                        AlbumStore.Album a = AlbumStore.get(AlbumListActivity.this).create(name);
                        open(a);
                    }
                });
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.setMargins(dp(12), dp(12), dp(12), dp(6));
        root.addView(add, alp);

        empty = new TextView(this);
        empty.setText(Lang.t(this,
                "No albums yet.\nCreate a new album, then add images & PDFs from any folder.",
                "Belum ada album.\nBuat album baru, lalu tambahkan gambar & PDF dari folder mana pun."));
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setTextColor(Color.GRAY);
        empty.setPadding(dp(24), dp(40), dp(24), dp(24));
        root.addView(empty);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setPadding(dp(12), dp(4), dp(12), dp(12));
        list.setClipToPadding(false);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override
            public View getView(int pos, View cv, ViewGroup parent) {
                AlbumStore.Album a = albums.get(pos);
                LinearLayout row = new LinearLayout(AlbumListActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.bg_card);
                row.setPadding(dp(14), dp(12), dp(14), dp(12));

                View badge = UiStyle.iconBadge(AlbumListActivity.this, R.drawable.ic_album,
                        UiStyle.PURPLE_SOFT, UiStyle.PURPLE, 42, 22);
                ((LinearLayout.LayoutParams) badge.getLayoutParams()).rightMargin = dp(12);
                row.addView(badge);

                TextView nameTv = new TextView(AlbumListActivity.this);
                nameTv.setText(a.name);
                nameTv.setTextSize(17);
                nameTv.setTextColor(0xFF1E293B);
                nameTv.setTypeface(nameTv.getTypeface(), android.graphics.Typeface.BOLD);
                row.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView countTv = new TextView(AlbumListActivity.this);
                countTv.setText(a.items.size() + " " + Lang.t(AlbumListActivity.this, "items", "item"));
                countTv.setTextSize(12);
                countTv.setTextColor(UiStyle.PRIMARY);
                countTv.setTypeface(countTv.getTypeface(), android.graphics.Typeface.BOLD);
                countTv.setPadding(dp(10), dp(4), dp(10), dp(4));
                GradientDrawable pill = new GradientDrawable();
                pill.setColor(UiStyle.TEAL_SOFT);
                pill.setCornerRadius(dp(12));
                UiStyle.setBg(countTv, pill);
                row.addView(countTv);

                LinearLayout wrap = new LinearLayout(AlbumListActivity.this);
                wrap.setPadding(0, dp(4), 0, dp(4));
                wrap.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                return wrap;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                open(albums.get(pos));
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                options(albums.get(pos));
                return true;
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        albums.clear();
        albums.addAll(AlbumStore.get(this).all());
        labels.clear();
        for (AlbumStore.Album a : albums) labels.add(a.name);
        adapter.notifyDataSetChanged();
        empty.setVisibility(albums.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void open(AlbumStore.Album a) {
        Intent i = new Intent(this, MediaGridActivity.class);
        i.putExtra(MediaGridActivity.EXTRA_MODE, MediaGridActivity.MODE_ALBUM);
        i.putExtra(MediaGridActivity.EXTRA_ALBUM_ID, a.id);
        startActivity(i);
    }

    private void options(final AlbumStore.Album a) {
        new AlertDialog.Builder(this)
                .setTitle(a.name)
                .setItems(new String[]{
                        Lang.t(this, "Rename", "Ganti nama"),
                        Lang.t(this, "Delete album", "Hapus album")
                }, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            AlbumUi.askName(AlbumListActivity.this,
                                    Lang.t(AlbumListActivity.this, "Rename album", "Ganti nama album"), a.name,
                                    new AlbumUi.NameCallback() {
                                        @Override
                                        public void onName(String name) {
                                            AlbumStore.get(AlbumListActivity.this).rename(a.id, name);
                                            onResume();
                                        }
                                    });
                        } else {
                            new AlertDialog.Builder(AlbumListActivity.this)
                                    .setMessage(Lang.t(AlbumListActivity.this,
                                            "Delete album \"" + a.name + "\"? (Original files are not deleted)",
                                            "Hapus album \"" + a.name + "\"? (File asli tidak dihapus)"))
                                    .setPositiveButton(Lang.t(AlbumListActivity.this, "Delete", "Hapus"), new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface d2, int w) {
                                            AlbumStore.get(AlbumListActivity.this).delete(a.id);
                                            onResume();
                                        }
                                    })
                                    .setNegativeButton(Lang.t(AlbumListActivity.this, "Cancel", "Batal"), null)
                                    .show();
                        }
                    }
                })
                .show();
    }
}
