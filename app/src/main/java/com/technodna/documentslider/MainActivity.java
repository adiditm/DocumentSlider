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
        root.addView(card("Buka File", "Cari & pilih satu atau beberapa gambar / PDF / dokumen Word (bisa dipersempit per folder dan jenis file).",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        withStorage(new Runnable() {
                            @Override
                            public void run() {
                                Intent i = new Intent(MainActivity.this, PickerActivity.class);
                                i.putExtra(PickerActivity.EXTRA_OPEN, true);
                                startActivity(i);
                            }
                        });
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
}
