package com.technodna.documentslider;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Callable;

/**
 * Captures a document photo with the system camera, lets the user trim excess margins or adjust
 * the 4 corners, saves the cropped JPEG into the standard Android Camera folder (DCIM/Camera),
 * and optionally adds it directly to an album or opens it in the viewer.
 */
public class DocumentScanActivity extends BaseActivity {
    public static final String EXTRA_ALBUM_ID = "album_id";

    private static final int REQ_CAMERA = 301;
    private static final String STATE_RAW = "raw_path";
    private static final String STATE_ROT = "rot_deg";
    private static final String STATE_LAUNCHED = "launched_cam";
    private static final int MAX_EXPORT_EDGE = 3072;

    private String albumId;
    private String rawPath;
    private int rotationDeg;
    private boolean launchedCamera;
    private boolean saving;

    private DocumentCropView cropView;
    private ProgressBar progress;
    private TextView hintTv;
    private Button retakeBtn, rotateBtn, fullBtn, saveBtn;
    private Bitmap previewBmp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        albumId = getIntent().getStringExtra(EXTRA_ALBUM_ID);
        if (b != null) {
            rawPath = b.getString(STATE_RAW);
            rotationDeg = b.getInt(STATE_ROT, 0);
            launchedCamera = b.getBoolean(STATE_LAUNCHED, false);
        }

        setTitle(Lang.t(this, "Photo Document", "Foto Dokumen"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF11161D);

        hintTv = new TextView(this);
        hintTv.setText(Lang.t(this,
                "Drag corners or edges to keep only the document area.",
                "Geser sudut atau sisi untuk mengambil area dokumennya saja."));
        hintTv.setTextColor(0xFFE2E8F0);
        hintTv.setTextSize(13);
        hintTv.setBackgroundColor(0xFF1E293B);
        hintTv.setPadding(dp(14), dp(8), dp(14), dp(8));
        root.addView(hintTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout stage = new FrameLayout(this);
        cropView = new DocumentCropView(this);
        stage.addView(cropView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER);
        progress.setVisibility(View.GONE);
        stage.addView(progress, plp);

        root.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(buildBottomBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);

        if (rawPath != null && new File(rawPath).isFile() && new File(rawPath).length() > 0) {
            loadPreview();
        } else if (!launchedCamera) {
            withStorage(new Runnable() {
                @Override
                public void run() {
                    launchCamera();
                }
            });
        }
    }

    private View buildBottomBar() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setBackgroundColor(0xFF1E293B);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(12));

        retakeBtn = UiStyle.styledBtn(this, Lang.t(this, "Retake", "Foto Ulang"),
                R.drawable.ic_camera, 0xFF334155, Color.WHITE, 0);
        retakeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!saving) withStorage(new Runnable() {
                    @Override
                    public void run() {
                        launchCamera();
                    }
                });
            }
        });
        row.addView(retakeBtn, btnLp());

        rotateBtn = UiStyle.styledBtn(this, Lang.t(this, "Rotate 90°", "Putar 90°"),
                R.drawable.ic_rotate, 0xFF334155, Color.WHITE, 0);
        rotateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rotatePreview90();
            }
        });
        row.addView(rotateBtn, btnLp());

        fullBtn = UiStyle.styledBtn(this, Lang.t(this, "Full", "Penuh"),
                R.drawable.ic_select_all, 0xFF334155, Color.WHITE, 0);
        fullBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!saving && previewBmp != null) cropView.selectFull();
            }
        });
        row.addView(fullBtn, btnLp());

        saveBtn = UiStyle.styledBtn(this, Lang.t(this, "Save", "Simpan"),
                R.drawable.ic_check, UiStyle.EMERALD, Color.WHITE, 0);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCropped();
            }
        });
        row.addView(saveBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hsv.addView(row);
        setActionsEnabled(false);
        return hsv;
    }

    private LinearLayout.LayoutParams btnLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        return lp;
    }

    private void setActionsEnabled(boolean hasImage) {
        boolean ready = hasImage && !saving;
        if (retakeBtn != null) retakeBtn.setEnabled(!saving);
        if (rotateBtn != null) rotateBtn.setEnabled(ready);
        if (fullBtn != null) fullBtn.setEnabled(ready);
        if (saveBtn != null) saveBtn.setEnabled(ready);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(STATE_RAW, rawPath);
        out.putInt(STATE_ROT, rotationDeg);
        out.putBoolean(STATE_LAUNCHED, launchedCamera);
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            deleteTempRaw();
            if (previewBmp != null && !previewBmp.isRecycled()) {
                previewBmp.recycle();
                previewBmp = null;
            }
        }
        super.onDestroy();
    }

    private void deleteTempRaw() {
        if (rawPath != null) {
            try {
                File f = new File(rawPath);
                if (f.exists()) f.delete();
            } catch (Exception ignored) {
            }
        }
    }

    private void launchCamera() {
        File cacheDir = getExternalCacheDir();
        if (cacheDir == null) cacheDir = getCacheDir();
        if (cacheDir != null && !cacheDir.exists()) cacheDir.mkdirs();

        File nextRaw = new File(cacheDir, "scan_raw_" + System.currentTimeMillis() + ".jpg");
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        Uri outUri;
        if (Build.VERSION.SDK_INT >= 24) {
            outUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", nextRaw);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (Build.VERSION.SDK_INT >= 16) {
                intent.setClipData(ClipData.newRawUri("", outUri));
            }
        } else {
            outUri = Uri.fromFile(nextRaw);
        }
        intent.putExtra(MediaStore.EXTRA_OUTPUT, outUri);

        try {
            deleteTempRaw();
            rawPath = nextRaw.getAbsolutePath();
            launchedCamera = true;
            startActivityForResult(intent, REQ_CAMERA);
        } catch (Exception e) {
            Toast.makeText(this,
                    Lang.t(this, "No camera app available on this device", "Tidak ada aplikasi kamera di perangkat ini"),
                    Toast.LENGTH_LONG).show();
            if (previewBmp == null) finish();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_CAMERA) return;
        if (res != RESULT_OK) {
            if (previewBmp == null) finish();
            return;
        }

        File raw = rawPath == null ? null : new File(rawPath);
        if (raw == null || !raw.isFile() || raw.length() == 0) {
            if (!recoverFallbackCapture(data, raw)) {
                Toast.makeText(this,
                        Lang.t(this, "Could not capture photo", "Gagal mengambil foto"),
                        Toast.LENGTH_SHORT).show();
                if (previewBmp == null) finish();
                return;
            }
        }
        rotationDeg = 0;
        loadPreview();
    }

    private boolean recoverFallbackCapture(Intent data, File dst) {
        if (data == null || dst == null) return false;
        try {
            Uri uri = data.getData();
            if (uri != null) {
                InputStream in = getContentResolver().openInputStream(uri);
                if (in != null) {
                    try (OutputStream out = new FileOutputStream(dst)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    } finally {
                        in.close();
                    }
                    return dst.isFile() && dst.length() > 0;
                }
            }
            Bundle extras = data.getExtras();
            Object thumb = extras != null ? extras.get("data") : null;
            if (thumb instanceof Bitmap) {
                try (OutputStream out = new FileOutputStream(dst)) {
                    ((Bitmap) thumb).compress(Bitmap.CompressFormat.JPEG, 95, out);
                }
                return dst.isFile() && dst.length() > 0;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void loadPreview() {
        final String path = rawPath;
        final int rot = rotationDeg;
        if (path == null) return;
        progress.setVisibility(View.VISIBLE);
        setActionsEnabled(false);

        Bg.call(new Callable<Bitmap>() {
            @Override
            public Bitmap call() {
                Bitmap b = ThumbLoader.decodeWithLimit(getApplicationContext(),
                        Uri.fromFile(new File(path)), PdfDoc.MAX_EDGE, PdfDoc.MAX_EDGE, false);
                if (b == null) return null;
                return rotateBitmap(b, rot);
            }
        }, new Bg.Callback<Bitmap>() {
            @Override
            public void done(Bitmap b) {
                progress.setVisibility(View.GONE);
                if (isFinishing()) {
                    if (b != null && !b.isRecycled()) b.recycle();
                    return;
                }
                if (b == null) {
                    Toast.makeText(DocumentScanActivity.this,
                            Lang.t(DocumentScanActivity.this, "Cannot read captured photo", "Tidak bisa membaca hasil foto"),
                            Toast.LENGTH_SHORT).show();
                    setActionsEnabled(previewBmp != null);
                    if (previewBmp == null) finish();
                    return;
                }
                if (previewBmp != null && previewBmp != b && !previewBmp.isRecycled()) previewBmp.recycle();
                previewBmp = b;
                cropView.setBitmap(b, true);
                setActionsEnabled(true);
            }
        });
    }

    private void rotatePreview90() {
        if (saving || previewBmp == null || previewBmp.isRecycled()) return;
        Bitmap rotated = rotateBitmap(previewBmp, 90);
        if (rotated != null && rotated != previewBmp) {
            previewBmp.recycle();
            previewBmp = rotated;
            rotationDeg = (rotationDeg + 90) % 360;
            cropView.setBitmap(previewBmp, true);
        }
    }

    private static Bitmap rotateBitmap(Bitmap b, int deg) {
        int d = ((deg % 360) + 360) % 360;
        if (b == null || d == 0) return b;
        try {
            Matrix m = new Matrix();
            m.postRotate(d);
            return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        } catch (OutOfMemoryError oom) {
            return b;
        }
    }

    private void saveCropped() {
        if (saving || previewBmp == null || rawPath == null) return;
        final float[] corners = cropView.getNormalizedCorners();
        final String srcPath = rawPath;
        final int rot = rotationDeg;
        saving = true;
        progress.setVisibility(View.VISIBLE);
        setActionsEnabled(false);

        Bg.call(new Callable<MediaItem>() {
            @Override
            public MediaItem call() throws Exception {
                Bitmap src = ThumbLoader.decodeWithLimit(getApplicationContext(),
                        Uri.fromFile(new File(srcPath)), MAX_EXPORT_EDGE, MAX_EXPORT_EDGE, false);
                if (src == null) {
                    src = previewBmp;
                } else if (rot != 0) {
                    Bitmap r = rotateBitmap(src, rot);
                    if (r != src) src.recycle();
                    src = r;
                }
                Bitmap cropped = DocumentCropView.cropPerspective(src, corners, MAX_EXPORT_EDGE);
                if (src != previewBmp && !src.isRecycled()) src.recycle();
                if (cropped == null) throw new IOException("Crop failed");
                try {
                    return saveJpegToCameraDir(cropped);
                } finally {
                    if (!cropped.isRecycled()) cropped.recycle();
                }
            }
        }, new Bg.Callback<MediaItem>() {
            @Override
            public void done(MediaItem saved) {
                saving = false;
                progress.setVisibility(View.GONE);
                setActionsEnabled(previewBmp != null);
                if (isFinishing()) return;
                if (saved == null) {
                    Toast.makeText(DocumentScanActivity.this,
                            Lang.t(DocumentScanActivity.this,
                                    "Failed to save photo to Camera folder",
                                    "Gagal menyimpan foto ke folder Kamera"),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                onSaved(saved);
            }
        });
    }

    private MediaItem saveJpegToCameraDir(Bitmap bmp) throws IOException {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String baseName = "DOC_" + stamp;
        File dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM);
        File camDir = new File(dcim, "Camera");
        if (camDir.exists() || camDir.mkdirs()) {
            File outFile = new File(camDir, baseName + ".jpg");
            int idx = 1;
            while (outFile.exists()) {
                outFile = new File(camDir, baseName + "_" + idx++ + ".jpg");
            }
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)) {
                    throw new IOException("JPEG compress failed");
                }
                fos.flush();
                MediaScannerConnection.scanFile(getApplicationContext(),
                        new String[]{outFile.getAbsolutePath()},
                        new String[]{"image/jpeg"}, null);
                return MediaItem.fromFile(outFile);
            } catch (IOException e) {
                if (Build.VERSION.SDK_INT < 29) throw e;
                // On Android 11+ if direct legacy path write is denied, fall back to MediaStore
            }
        }
        return saveViaMediaStore(bmp, baseName + ".jpg");
    }

    private MediaItem saveViaMediaStore(Bitmap bmp, String fileName) throws IOException {
        ContentResolver cr = getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        if (Build.VERSION.SDK_INT >= 29) {
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new IOException("MediaStore insert failed");
        try (OutputStream out = cr.openOutputStream(uri)) {
            if (out == null || !bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                throw new IOException("JPEG write failed");
            }
        } catch (IOException e) {
            cr.delete(uri, null, null);
            throw e;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.Images.Media.IS_PENDING, 0);
            cr.update(uri, done, null, null);
        }
        return MediaItem.fromUri(this, uri);
    }

    private void onSaved(final MediaItem saved) {
        if (albumId != null) {
            AlbumStore store = AlbumStore.get(this);
            AlbumStore.Album al = store.find(albumId);
            store.addItems(albumId, Collections.singletonList(saved));
            String albumName = al != null ? al.name : Lang.t(this, "album", "album");
            Toast.makeText(this,
                    Lang.t(this,
                            "Saved to Camera folder & added to \"" + albumName + "\"",
                            "Disimpan ke folder Kamera & ditambahkan ke \"" + albumName + "\""),
                    Toast.LENGTH_LONG).show();

            String[] choices = {
                    Lang.t(this, "Photo another page", "Foto halaman lagi"),
                    Lang.t(this, "View document", "Lihat dokumen"),
                    Lang.t(this, "Done", "Selesai")
            };
            new AlertDialog.Builder(this)
                    .setTitle(saved.name)
                    .setItems(choices, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            if (which == 0) launchCamera();
                            else if (which == 1) openInViewer(saved);
                            else finish();
                        }
                    })
                    .setOnCancelListener(new DialogInterface.OnCancelListener() {
                        @Override
                        public void onCancel(DialogInterface d) {
                            finish();
                        }
                    })
                    .show();
            return;
        }

        String[] choices = {
                Lang.t(this, "View document", "Buka dokumen"),
                Lang.t(this, "Add to album…", "Masukkan ke album…"),
                Lang.t(this, "Photo another page", "Foto halaman lagi"),
                Lang.t(this, "Done", "Selesai")
        };
        new AlertDialog.Builder(this)
                .setTitle(Lang.t(this, "Saved to DCIM/Camera", "Tersimpan di DCIM/Camera") + " (" + saved.name + ")")
                .setItems(choices, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        switch (which) {
                            case 0:
                                openInViewer(saved);
                                break;
                            case 1:
                                AlbumUi.addToAlbum(DocumentScanActivity.this,
                                        Collections.singletonList(saved), new Runnable() {
                                            @Override
                                            public void run() {
                                                finish();
                                            }
                                        });
                                break;
                            case 2:
                                launchCamera();
                                break;
                            default:
                                finish();
                                break;
                        }
                    }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override
                    public void onCancel(DialogInterface d) {
                        finish();
                    }
                })
                .show();
    }

    private void openInViewer(MediaItem item) {
        Session.set(Collections.singletonList(item), item.name);
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra(ViewerActivity.EXTRA_START, 0);
        startActivity(i);
        finish();
    }
}
