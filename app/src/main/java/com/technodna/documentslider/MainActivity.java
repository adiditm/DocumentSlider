package com.technodna.documentslider;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends BaseActivity {
    private static final int REQ_PICK_FILES = 1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        withStorage(new Runnable() {
            @Override
            public void run() {
            }
        });
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText("Document Slider");
        title.setTextSize(28);
        title.setTextColor(getResources().getColor(R.color.primary_dark));
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Lihat gambar & dokumen PDF, geser kiri-kanan, dan susun album sendiri.");
        sub.setTextSize(14);
        sub.setTextColor(Color.DKGRAY);
        sub.setPadding(0, dp(4), 0, dp(20));
        root.addView(sub);

        root.addView(card("Buka Folder", "Tampilkan seluruh isi satu folder sebagai thumbnail (urut nama).",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        withStorage(new Runnable() {
                            @Override
                            public void run() {
                                startActivity(new Intent(MainActivity.this, FolderBrowserActivity.class));
                            }
                        });
                    }
                }));
        root.addView(card("Buka File", "Pilih satu atau beberapa gambar / PDF / dokumen Word secara individu.",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickFiles();
                    }
                }));
        root.addView(card("Album", "Kumpulkan gambar & PDF dari berbagai folder, atur urutannya sendiri.",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        withStorage(new Runnable() {
                            @Override
                            public void run() {
                                startActivity(new Intent(MainActivity.this, AlbumListActivity.class));
                            }
                        });
                    }
                }));
        setContentView(sv);
    }

    private View card(String title, String desc, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundResource(R.drawable.bg_card);
        c.setPadding(dp(20), dp(20), dp(20), dp(20));
        c.setClickable(true);
        c.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        c.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(20);
        t.setTextColor(getResources().getColor(R.color.primary));
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        c.addView(t);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(14);
        d.setTextColor(Color.DKGRAY);
        d.setPadding(0, dp(4), 0, 0);
        c.addView(d);
        return c;
    }

    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "application/pdf", "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Pilih gambar / PDF"), REQ_PICK_FILES);
        } catch (Exception e) {
            Toast.makeText(this, "Tidak ada aplikasi pemilih file", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK_FILES || res != RESULT_OK || data == null) return;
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
