package com.technodna.documentslider;

import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.io.File;
import java.util.concurrent.Callable;

public class MainActivity extends BaseActivity {
    private static final int REQ_EXPORT_BACKUP = 21;
    private static final int REQ_IMPORT_BACKUP = 22;

    private TextView backupDesc;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        withStorage(new Runnable() {
            @Override
            public void run() {
                updateBackupDesc();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateBackupDesc();
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(24));
        sv.addView(root);

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF00796B, 0xFF155E75});
        heroBg.setCornerRadius(dp(14));
        UiStyle.setBg(hero, heroBg);
        hero.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(18);
        hero.setLayoutParams(hlp);

        TextView title = new TextView(this);
        title.setText("Document Slider");
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        hero.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Lihat gambar, PDF & dokumen Word, beri anotasi pensil, geser kiri-kanan, dan susun album sendiri.");
        sub.setTextSize(13.5f);
        sub.setTextColor(0xE6FFFFFF);
        sub.setPadding(0, dp(6), 0, 0);
        hero.addView(sub);
        root.addView(hero);

        root.addView(card(R.drawable.ic_folder, UiStyle.AMBER_SOFT, UiStyle.AMBER,
                "Buka Folder", "Tampilkan seluruh isi satu folder sebagai thumbnail (urut nama).",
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
        root.addView(card(R.drawable.ic_file_search, UiStyle.BLUE_SOFT, UiStyle.BLUE,
                "Buka File", "Cari & pilih satu atau beberapa gambar / PDF / dokumen Word (bisa dipersempit per folder dan jenis file).",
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
        root.addView(card(R.drawable.ic_album, UiStyle.PURPLE_SOFT, UiStyle.PURPLE,
                "Album", "Kumpulkan gambar & PDF dari berbagai folder, atur urutannya sendiri.",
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

        View backupCard = card(R.drawable.ic_backup, UiStyle.EMERALD_SOFT, UiStyle.EMERALD,
                "Cadangan & Pulihkan", "Menyimpan album, pengaturan & anotasi agar aman saat install ulang.",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showBackupDialog();
                    }
                });
        backupDesc = backupCard.findViewById(android.R.id.text2);
        root.addView(backupCard);
        setContentView(sv);
        updateBackupDesc();
    }

    private void updateBackupDesc() {
        if (backupDesc == null) return;
        if (AppBackup.canWriteExternal(this)) {
            boolean has = AppBackup.hasExternalBackup();
            backupDesc.setText(has
                    ? "Cadangan otomatis aktif di Documents/DocumentSlider (aman saat install ulang)."
                    : "Cadangan otomatis aktif di Documents/DocumentSlider. Ekspor/impor file juga tersedia.");
        } else {
            backupDesc.setText("Ketuk untuk cadangkan/pulihkan album, pengaturan & anotasi atau ekspor ke file.");
        }
    }

    private void showBackupDialog() {
        String[] opts = {
                "Cadangkan sekarang ke Documents",
                "Pulihkan dari Documents",
                "Ekspor ke file cadangan…",
                "Impor dari file cadangan…"
        };
        new AlertDialog.Builder(this)
                .setTitle("Cadangan & Pulihkan")
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        switch (which) {
                            case 0:
                                withStorage(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!AppBackup.canWriteExternal(MainActivity.this)) {
                                            Toast.makeText(MainActivity.this,
                                                    "Izin tulis penyimpanan tidak tersedia; gunakan Ekspor ke file.",
                                                    Toast.LENGTH_LONG).show();
                                            return;
                                        }
                                        AppBackup.syncAllAsync(MainActivity.this);
                                        Toast.makeText(MainActivity.this,
                                                "Album, pengaturan & anotasi dicadangkan ke Documents/DocumentSlider",
                                                Toast.LENGTH_LONG).show();
                                        updateBackupDesc();
                                    }
                                });
                                break;
                            case 1:
                                withStorage(new Runnable() {
                                    @Override
                                    public void run() {
                                        Bg.call(new Callable<Boolean>() {
                                            @Override
                                            public Boolean call() {
                                                return AppBackup.forceRestoreFromExternal(MainActivity.this);
                                            }
                                        }, new Bg.Callback<Boolean>() {
                                            @Override
                                            public void done(Boolean ok) {
                                                Toast.makeText(MainActivity.this,
                                                        Boolean.TRUE.equals(ok)
                                                                ? "Album, pengaturan & anotasi berhasil dipulihkan"
                                                                : "Cadangan belum ditemukan di Documents/DocumentSlider",
                                                        Toast.LENGTH_LONG).show();
                                                updateBackupDesc();
                                            }
                                        });
                                    }
                                });
                                break;
                            case 2: {
                                if (Build.VERSION.SDK_INT >= 19) {
                                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                                    i.addCategory(Intent.CATEGORY_OPENABLE);
                                    i.setType("application/json");
                                    i.putExtra(Intent.EXTRA_TITLE, "DocumentSlider-backup.json");
                                    try {
                                        startActivityForResult(i, REQ_EXPORT_BACKUP);
                                    } catch (Exception e) {
                                        Toast.makeText(MainActivity.this, "Tidak ada pemilih file sistem", Toast.LENGTH_SHORT).show();
                                    }
                                } else {
                                    withStorage(new Runnable() {
                                        @Override
                                        public void run() {
                                            File dir = AppBackup.externalDir();
                                            if (!dir.exists()) dir.mkdirs();
                                            final File out = new File(dir, "DocumentSlider-backup.json");
                                            Bg.call(new Callable<Boolean>() {
                                                @Override
                                                public Boolean call() {
                                                    return AppBackup.exportToUri(MainActivity.this, Uri.fromFile(out));
                                                }
                                            }, new Bg.Callback<Boolean>() {
                                                @Override
                                                public void done(Boolean ok) {
                                                    Toast.makeText(MainActivity.this,
                                                            Boolean.TRUE.equals(ok)
                                                                    ? "Cadangan disimpan ke " + out.getAbsolutePath()
                                                                    : "Gagal menyimpan file cadangan",
                                                            Toast.LENGTH_LONG).show();
                                                }
                                            });
                                        }
                                    });
                                }
                                break;
                            }
                            case 3: {
                                Intent i = new Intent(Build.VERSION.SDK_INT >= 19
                                        ? Intent.ACTION_OPEN_DOCUMENT
                                        : Intent.ACTION_GET_CONTENT);
                                i.addCategory(Intent.CATEGORY_OPENABLE);
                                i.setType("*/*");
                                try {
                                    startActivityForResult(
                                            Build.VERSION.SDK_INT >= 19 ? i : Intent.createChooser(i, "Pilih file cadangan"),
                                            REQ_IMPORT_BACKUP);
                                } catch (Exception e) {
                                    Toast.makeText(MainActivity.this, "Tidak ada pemilih file sistem", Toast.LENGTH_SHORT).show();
                                }
                                break;
                            }
                            default:
                                break;
                        }
                    }
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (req == REQ_EXPORT_BACKUP) {
            Bg.call(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return AppBackup.exportToUri(MainActivity.this, uri);
                }
            }, new Bg.Callback<Boolean>() {
                @Override
                public void done(Boolean ok) {
                    Toast.makeText(MainActivity.this,
                            Boolean.TRUE.equals(ok) ? "File cadangan berhasil disimpan" : "Gagal menyimpan file cadangan",
                            Toast.LENGTH_LONG).show();
                }
            });
        } else if (req == REQ_IMPORT_BACKUP) {
            Bg.call(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return AppBackup.importFromUri(MainActivity.this, uri);
                }
            }, new Bg.Callback<Boolean>() {
                @Override
                public void done(Boolean ok) {
                    Toast.makeText(MainActivity.this,
                            Boolean.TRUE.equals(ok)
                                    ? "Album, pengaturan & anotasi berhasil diimpor"
                                    : "File cadangan tidak valid atau gagal dibaca",
                            Toast.LENGTH_LONG).show();
                    updateBackupDesc();
                }
            });
        }
    }

    private View card(int iconRes, int badgeBg, int accentColor, String title, String desc, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setBackgroundResource(R.drawable.bg_card);
        c.setPadding(dp(16), dp(16), dp(14), dp(16));
        c.setClickable(true);
        c.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        c.setGravity(Gravity.CENTER_VERTICAL);

        View badge = UiStyle.iconBadge(this, iconRes, badgeBg, accentColor, 46, 24);
        LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) badge.getLayoutParams();
        blp.rightMargin = dp(14);
        c.addView(badge);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(18);
        t.setTextColor(accentColor);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        textCol.addView(t);

        TextView d = new TextView(this);
        d.setId(android.R.id.text2);
        d.setText(desc);
        d.setTextSize(13.5f);
        d.setTextColor(0xFF475569);
        d.setPadding(0, dp(3), 0, 0);
        textCol.addView(d);

        c.addView(textCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chev = new ImageView(this);
        chev.setImageDrawable(UiStyle.tintedIcon(this, R.drawable.ic_chevron_right, 0xFF94A3B8, 20));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(20), dp(20));
        clp.leftMargin = dp(8);
        c.addView(chev, clp);
        return c;
    }
}
