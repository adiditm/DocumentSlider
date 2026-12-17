package com.technodna.documentslider;

import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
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
    private String builtLang;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        withStorage(new Runnable() {
            @Override
            public void run() {
                if (!Lang.get(MainActivity.this).equals(builtLang)) buildUi();
                else updateBackupDesc();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Lang.get(this).equals(builtLang)) {
            buildUi();
            supportInvalidateOptionsMenu();
        } else {
            updateBackupDesc();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, Lang.t(this, "Language: English", "Bahasa: Indonesia"))
                .setIcon(UiStyle.tintedIcon(this, R.drawable.ic_language, Color.WHITE, 22))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1) {
            switchLanguage();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void switchLanguage() {
        Lang.toggle(this);
        buildUi();
        supportInvalidateOptionsMenu();
        Toast.makeText(this,
                Lang.t(this, "Language set to English", "Bahasa diubah ke Indonesia"),
                Toast.LENGTH_SHORT).show();
    }

    private void buildUi() {
        builtLang = Lang.get(this);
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

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Document Slider");
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView langPill = new TextView(this);
        langPill.setTextColor(Color.WHITE);
        langPill.setTextSize(12.5f);
        langPill.setTypeface(langPill.getTypeface(), android.graphics.Typeface.BOLD);
        langPill.setGravity(Gravity.CENTER_VERTICAL);
        langPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable langBg = new GradientDrawable();
        langBg.setColor(0x33FFFFFF);
        langBg.setCornerRadius(dp(14));
        langBg.setStroke(Math.max(1, dp(1)), 0x55FFFFFF);
        UiStyle.setBg(langPill, langBg);
        UiStyle.setBtnContent(this, langPill, Lang.t(this, "EN / ID", "ID / EN"), R.drawable.ic_language, Color.WHITE, 16);
        langPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchLanguage();
            }
        });
        titleRow.addView(langPill);
        hero.addView(titleRow);

        TextView sub = new TextView(this);
        sub.setText(Lang.t(this,
                "View images, PDFs & Word documents, add pencil annotations, swipe left/right, and organize custom albums.",
                "Lihat gambar, PDF & dokumen Word, beri anotasi pensil, geser kiri-kanan, dan susun album sendiri."));
        sub.setTextSize(13.5f);
        sub.setTextColor(0xE6FFFFFF);
        sub.setPadding(0, dp(6), 0, 0);
        hero.addView(sub);
        root.addView(hero);

        root.addView(card(R.drawable.ic_folder, UiStyle.AMBER_SOFT, UiStyle.AMBER,
                Lang.t(this, "Open Folder", "Buka Folder"),
                Lang.t(this, "Show all supported files in a folder as thumbnails (sorted by name).",
                        "Tampilkan seluruh isi satu folder sebagai thumbnail (urut nama)."),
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
                Lang.t(this, "Open Files", "Buka File"),
                Lang.t(this, "Find & select one or more images / PDFs / Word documents (filter by folder and file type).",
                        "Cari & pilih satu atau beberapa gambar / PDF / dokumen Word (bisa dipersempit per folder dan jenis file)."),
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
                Lang.t(this, "Albums", "Album"),
                Lang.t(this, "Collect images & PDFs from any folder and arrange their order yourself.",
                        "Kumpulkan gambar & PDF dari berbagai folder, atur urutannya sendiri."),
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

        root.addView(card(R.drawable.ic_camera, UiStyle.TEAL_SOFT, UiStyle.PRIMARY,
                Lang.t(this, "Photo Document", "Foto Dokumen"),
                Lang.t(this, "Photograph sheet music or documents, crop out margins, save to Camera & add to albums.",
                        "Foto partitur atau dokumen, potong sisa pinggiran, simpan ke folder Kamera & masukkan ke album."),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        withStorage(new Runnable() {
                            @Override
                            public void run() {
                                startActivity(new Intent(MainActivity.this, DocumentScanActivity.class));
                            }
                        });
                    }
                }));

        View backupCard = card(R.drawable.ic_backup, UiStyle.EMERALD_SOFT, UiStyle.EMERALD,
                Lang.t(this, "Backup & Restore", "Cadangan & Pulihkan"),
                Lang.t(this, "Keep albums, settings & annotations safe across reinstalls.",
                        "Menyimpan album, pengaturan & anotasi agar aman saat install ulang."),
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
                    ? Lang.t(this,
                    "Auto-backup active in Documents/DocumentSlider (safe across reinstalls).",
                    "Cadangan otomatis aktif di Documents/DocumentSlider (aman saat install ulang).")
                    : Lang.t(this,
                    "Auto-backup active in Documents/DocumentSlider. File export/import is also available.",
                    "Cadangan otomatis aktif di Documents/DocumentSlider. Ekspor/impor file juga tersedia."));
        } else {
            backupDesc.setText(Lang.t(this,
                    "Tap to back up or restore albums, settings & annotations, or export to a file.",
                    "Ketuk untuk cadangkan/pulihkan album, pengaturan & anotasi atau ekspor ke file."));
        }
    }

    private void showBackupDialog() {
        String[] opts = {
                Lang.t(this, "Back up now to Documents", "Cadangkan sekarang ke Documents"),
                Lang.t(this, "Restore from Documents", "Pulihkan dari Documents"),
                Lang.t(this, "Export to backup file…", "Ekspor ke file cadangan…"),
                Lang.t(this, "Import from backup file…", "Impor dari file cadangan…")
        };
        new AlertDialog.Builder(this)
                .setTitle(Lang.t(this, "Backup & Restore", "Cadangan & Pulihkan"))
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
                                                    Lang.t(MainActivity.this,
                                                            "Write storage permission unavailable; use Export to file.",
                                                            "Izin tulis penyimpanan tidak tersedia; gunakan Ekspor ke file."),
                                                    Toast.LENGTH_LONG).show();
                                            return;
                                        }
                                        AppBackup.syncAllAsync(MainActivity.this);
                                        Toast.makeText(MainActivity.this,
                                                Lang.t(MainActivity.this,
                                                        "Albums, settings & annotations backed up to Documents/DocumentSlider",
                                                        "Album, pengaturan & anotasi dicadangkan ke Documents/DocumentSlider"),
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
                                                                ? Lang.t(MainActivity.this,
                                                                "Albums, settings & annotations restored",
                                                                "Album, pengaturan & anotasi berhasil dipulihkan")
                                                                : Lang.t(MainActivity.this,
                                                                "No backup found in Documents/DocumentSlider",
                                                                "Cadangan belum ditemukan di Documents/DocumentSlider"),
                                                        Toast.LENGTH_LONG).show();
                                                if (!Lang.get(MainActivity.this).equals(builtLang)) {
                                                    buildUi();
                                                    supportInvalidateOptionsMenu();
                                                } else {
                                                    updateBackupDesc();
                                                }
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
                                        Toast.makeText(MainActivity.this,
                                                Lang.t(MainActivity.this, "No system file picker available", "Tidak ada pemilih file sistem"),
                                                Toast.LENGTH_SHORT).show();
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
                                                                    ? Lang.t(MainActivity.this, "Backup saved to ", "Cadangan disimpan ke ") + out.getAbsolutePath()
                                                                    : Lang.t(MainActivity.this, "Failed to save backup file", "Gagal menyimpan file cadangan"),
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
                                            Build.VERSION.SDK_INT >= 19 ? i : Intent.createChooser(i,
                                                    Lang.t(MainActivity.this, "Select backup file", "Pilih file cadangan")),
                                            REQ_IMPORT_BACKUP);
                                } catch (Exception e) {
                                    Toast.makeText(MainActivity.this,
                                            Lang.t(MainActivity.this, "No system file picker available", "Tidak ada pemilih file sistem"),
                                            Toast.LENGTH_SHORT).show();
                                }
                                break;
                            }
                            default:
                                break;
                        }
                    }
                })
                .setNegativeButton(Lang.t(this, "Close", "Tutup"), null)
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
                            Boolean.TRUE.equals(ok)
                                    ? Lang.t(MainActivity.this, "Backup file saved", "File cadangan berhasil disimpan")
                                    : Lang.t(MainActivity.this, "Failed to save backup file", "Gagal menyimpan file cadangan"),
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
                                    ? Lang.t(MainActivity.this, "Albums, settings & annotations imported", "Album, pengaturan & anotasi berhasil diimpor")
                                    : Lang.t(MainActivity.this, "Invalid or unreadable backup file", "File cadangan tidak valid atau gagal dibaca"),
                            Toast.LENGTH_LONG).show();
                    if (!Lang.get(MainActivity.this).equals(builtLang)) {
                        buildUi();
                        supportInvalidateOptionsMenu();
                    } else {
                        updateBackupDesc();
                    }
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
