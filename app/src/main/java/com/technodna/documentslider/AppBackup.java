package com.technodna.documentslider;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persistent backup & auto-restore in Documents/DocumentSlider/ plus portable SAF JSON export/import.
 * Preserves albums, viewer/filter settings, and annotations across uninstall/reinstall.
 */
public final class AppBackup {
    private static final String PREF_META = "backup_meta";
    private static final String KEY_INITIALIZED = "initialized";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private static boolean checkedThisProcess;

    private AppBackup() {
    }

    public static File externalDir() {
        String docsType = Build.VERSION.SDK_INT >= 19 ? Environment.DIRECTORY_DOCUMENTS : "Documents";
        File docs = Environment.getExternalStoragePublicDirectory(docsType);
        return new File(docs, "DocumentSlider");
    }

    public static boolean canReadExternal(Context c) {
        return Build.VERSION.SDK_INT < 23
                || ContextCompat.checkSelfPermission(c, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean canWriteExternal(Context c) {
        return Build.VERSION.SDK_INT < 23
                || ContextCompat.checkSelfPermission(c, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasExternalBackup() {
        File ext = externalDir();
        if (!ext.isDirectory()) return false;
        File albums = new File(ext, "albums.json");
        File settings = new File(ext, "settings.json");
        File annDir = new File(ext, "annotations");
        if (albums.isFile() && albums.length() > 0) return true;
        if (settings.isFile() && settings.length() > 0) return true;
        if (annDir.isDirectory()) {
            File[] files = annDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile() && f.getName().endsWith(".json")) return true;
                }
            }
        }
        return false;
    }

    /**
     * On first run after install (once storage permission is granted), restores albums/settings/annotations
     * from Documents/DocumentSlider if present, or mirrors existing internal data outward.
     */
    public static synchronized boolean restoreOrInit(Context c) {
        final Context app = c.getApplicationContext();
        if (checkedThisProcess) return false;
        if (!canReadExternal(app)) return false;
        checkedThisProcess = true;

        SharedPreferences meta = app.getSharedPreferences(PREF_META, Context.MODE_PRIVATE);
        boolean initialized = meta.getBoolean(KEY_INITIALIZED, false);
        if (!initialized) {
            if (hasExternalBackup()) {
                boolean restored = restoreFromExternalInternal(app, false);
                meta.edit().putBoolean(KEY_INITIALIZED, true).apply();
                if (restored) {
                    Bg.UI.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(app, Lang.t(app,
                                    "Albums, settings & annotations restored automatically",
                                    "Album, pengaturan & anotasi dipulihkan otomatis"), Toast.LENGTH_LONG).show();
                        }
                    });
                    return true;
                }
                return false;
            }
            meta.edit().putBoolean(KEY_INITIALIZED, true).apply();
            syncAllAsync(app);
            return false;
        }

        File ext = externalDir();
        File intAlbums = new File(app.getFilesDir(), "albums.json");
        if (!ext.exists() || (intAlbums.isFile() && !new File(ext, "albums.json").isFile())
                || !new File(ext, "settings.json").isFile()) {
            syncAllAsync(app);
        }
        return false;
    }

    public static synchronized boolean forceRestoreFromExternal(Context c) {
        Context app = c.getApplicationContext();
        if (!canReadExternal(app) || !hasExternalBackup()) return false;
        boolean ok = restoreFromExternalInternal(app, true);
        app.getSharedPreferences(PREF_META, Context.MODE_PRIVATE).edit().putBoolean(KEY_INITIALIZED, true).apply();
        return ok;
    }

    private static boolean restoreFromExternalInternal(Context app, boolean overwrite) {
        File ext = externalDir();
        boolean changed = false;

        // 1. Albums
        File extAlbums = new File(ext, "albums.json");
        File intAlbums = new File(app.getFilesDir(), "albums.json");
        if (extAlbums.isFile() && extAlbums.length() > 0) {
            boolean shouldCopy = overwrite || !intAlbums.isFile() || intAlbums.length() == 0 || isAlbumsEmpty(intAlbums);
            if (shouldCopy) {
                String json = readText(extAlbums);
                if (json != null && writeAtomic(intAlbums, json)) changed = true;
            }
        }

        // 2. Settings
        File extSettings = new File(ext, "settings.json");
        if (extSettings.isFile() && extSettings.length() > 0) {
            try {
                String json = readText(extSettings);
                if (json != null) {
                    applySettingsJson(app, new JSONObject(json));
                    changed = true;
                }
            } catch (Exception ignored) {
            }
        }

        // 3. Annotations
        File extAnn = new File(ext, "annotations");
        File intAnn = new File(app.getFilesDir(), "annotations");
        if (extAnn.isDirectory()) {
            File[] files = extAnn.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (!f.isFile() || !f.getName().endsWith(".json")) continue;
                    File dst = new File(intAnn, f.getName());
                    if (overwrite || !dst.isFile()) {
                        String data = readText(f);
                        if (data != null && writeAtomic(dst, data)) changed = true;
                    }
                }
            }
        }

        if (changed) {
            AlbumStore.get(app).reload();
            AnnotationStore.get(app).reload();
        }
        return changed;
    }

    public static void syncAlbumsAsync(Context c, final String albumsJson) {
        final Context app = c.getApplicationContext();
        if (albumsJson == null) return;
        IO.execute(new Runnable() {
            @Override
            public void run() {
                if (!canWriteExternal(app)) return;
                File ext = ensureExternalDir();
                if (ext == null) return;
                writeAtomic(new File(ext, "albums.json"), albumsJson);
            }
        });
    }

    public static void syncSettingsAsync(Context c) {
        final Context app = c.getApplicationContext();
        final String payload = buildSettingsJson(app).toString();
        IO.execute(new Runnable() {
            @Override
            public void run() {
                if (!canWriteExternal(app)) return;
                File ext = ensureExternalDir();
                if (ext == null) return;
                writeAtomic(new File(ext, "settings.json"), payload);
            }
        });
    }

    public static void syncAnnotationFileAsync(Context c, final String fileName, final String payloadOrNull) {
        final Context app = c.getApplicationContext();
        if (fileName == null || fileName.isEmpty()) return;
        final String safeName = new File(fileName).getName();
        IO.execute(new Runnable() {
            @Override
            public void run() {
                if (!canWriteExternal(app)) return;
                File ext = ensureExternalDir();
                if (ext == null) return;
                File annDir = new File(ext, "annotations");
                File target = new File(annDir, safeName);
                if (payloadOrNull == null) {
                    try {
                        if (target.exists()) target.delete();
                    } catch (Exception ignored) {
                    }
                } else {
                    if (!annDir.exists()) annDir.mkdirs();
                    writeAtomic(target, payloadOrNull);
                }
            }
        });
    }

    public static void syncAllAsync(Context c) {
        final Context app = c.getApplicationContext();
        final String settingsPayload = buildSettingsJson(app).toString();
        IO.execute(new Runnable() {
            @Override
            public void run() {
                if (!canWriteExternal(app)) return;
                File ext = ensureExternalDir();
                if (ext == null) return;

                File intAlbums = new File(app.getFilesDir(), "albums.json");
                if (intAlbums.isFile() && intAlbums.length() > 0) {
                    String data = readText(intAlbums);
                    if (data != null) writeAtomic(new File(ext, "albums.json"), data);
                }

                writeAtomic(new File(ext, "settings.json"), settingsPayload);

                File intAnn = new File(app.getFilesDir(), "annotations");
                File extAnn = new File(ext, "annotations");
                if (intAnn.isDirectory()) {
                    File[] files = intAnn.listFiles();
                    if (files != null && files.length > 0) {
                        if (!extAnn.exists()) extAnn.mkdirs();
                        for (File f : files) {
                            if (!f.isFile() || !f.getName().endsWith(".json")) continue;
                            String data = readText(f);
                            if (data != null) writeAtomic(new File(extAnn, f.getName()), data);
                        }
                    }
                }
            }
        });
    }

    // ------------------------------------------------------------------ SAF portable bundle

    public static boolean exportToUri(Context c, Uri destUri) {
        if (destUri == null) return false;
        try {
            JSONObject bundle = new JSONObject();
            bundle.put("version", 1);

            File intAlbums = new File(c.getFilesDir(), "albums.json");
            if (intAlbums.isFile() && intAlbums.length() > 0) {
                String raw = readText(intAlbums);
                if (raw != null) bundle.put("albums", new JSONObject(raw));
            }

            bundle.put("settings", buildSettingsJson(c));

            JSONObject annObj = new JSONObject();
            File intAnn = new File(c.getFilesDir(), "annotations");
            if (intAnn.isDirectory()) {
                File[] files = intAnn.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (!f.isFile() || !f.getName().endsWith(".json")) continue;
                        String raw = readText(f);
                        if (raw != null) annObj.put(f.getName(), new JSONObject(raw));
                    }
                }
            }
            bundle.put("annotations", annObj);

            OutputStream out = Build.VERSION.SDK_INT >= 19
                    ? c.getContentResolver().openOutputStream(destUri, "wt")
                    : c.getContentResolver().openOutputStream(destUri);
            if (out == null) return false;
            try {
                out.write(bundle.toString(2).getBytes(UTF8));
                out.flush();
            } finally {
                out.close();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean importFromUri(Context c, Uri srcUri) {
        if (srcUri == null) return false;
        try {
            InputStream in = c.getContentResolver().openInputStream(srcUri);
            if (in == null) return false;
            String raw;
            try {
                raw = readStream(in);
            } finally {
                in.close();
            }
            if (raw == null || raw.trim().isEmpty()) return false;
            JSONObject bundle = new JSONObject(raw);
            if (!bundle.has("albums") && !bundle.has("settings") && !bundle.has("annotations")) return false;

            if (bundle.has("albums")) {
                JSONObject albums = bundle.optJSONObject("albums");
                if (albums != null) {
                    writeAtomic(new File(c.getFilesDir(), "albums.json"), albums.toString());
                }
            }
            if (bundle.has("settings")) {
                JSONObject settings = bundle.optJSONObject("settings");
                if (settings != null) applySettingsJson(c, settings);
            }
            if (bundle.has("annotations")) {
                JSONObject annObj = bundle.optJSONObject("annotations");
                if (annObj != null) {
                    File intAnn = new File(c.getFilesDir(), "annotations");
                    if (!intAnn.exists()) intAnn.mkdirs();
                    Iterator<String> keys = annObj.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        String safe = new File(k).getName();
                        if (!safe.endsWith(".json")) continue;
                        JSONObject doc = annObj.optJSONObject(k);
                        if (doc != null) writeAtomic(new File(intAnn, safe), doc.toString());
                    }
                }
            }

            c.getSharedPreferences(PREF_META, Context.MODE_PRIVATE).edit().putBoolean(KEY_INITIALIZED, true).apply();
            checkedThisProcess = true;
            AlbumStore.get(c).reload();
            AnnotationStore.get(c).reload();
            syncAllAsync(c);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ helpers

    private static JSONObject buildSettingsJson(Context c) {
        SharedPreferences viewer = c.getSharedPreferences("viewer", Context.MODE_PRIVATE);
        SharedPreferences filters = c.getSharedPreferences("filters", Context.MODE_PRIVATE);
        JSONObject o = new JSONObject();
        try {
            o.put("pdfSlide", viewer.getBoolean("pdfSlide", false));
            o.put("annColor", viewer.getInt("annColor", 0xFFE53935));
            o.put("annWidth", (double) viewer.getFloat("annWidth", 0.007f));
            o.put("filterMask", filters.getInt("mask", MediaItem.KIND_ALL));
            o.put("lang", Lang.get(c));
        } catch (Exception ignored) {
        }
        return o;
    }

    private static void applySettingsJson(Context c, JSONObject o) {
        SharedPreferences.Editor ve = c.getSharedPreferences("viewer", Context.MODE_PRIVATE).edit();
        if (o.has("pdfSlide")) ve.putBoolean("pdfSlide", o.optBoolean("pdfSlide", false));
        if (o.has("annColor")) ve.putInt("annColor", o.optInt("annColor", 0xFFE53935));
        if (o.has("annWidth")) ve.putFloat("annWidth", (float) o.optDouble("annWidth", 0.007));
        if (o.has("lang")) ve.putString("lang", Lang.ID.equals(o.optString("lang", Lang.EN)) ? Lang.ID : Lang.EN);
        ve.apply();
        Lang.reload(c);

        if (o.has("filterMask")) {
            c.getSharedPreferences("filters", Context.MODE_PRIVATE).edit()
                    .putInt("mask", o.optInt("filterMask", MediaItem.KIND_ALL)).apply();
        }
    }

    private static boolean isAlbumsEmpty(File f) {
        try {
            String raw = readText(f);
            if (raw == null || raw.trim().isEmpty()) return true;
            JSONObject root = new JSONObject(raw);
            JSONArray arr = root.optJSONArray("albums");
            return arr == null || arr.length() == 0;
        } catch (Exception e) {
            return true;
        }
    }

    private static File ensureExternalDir() {
        File ext = externalDir();
        try {
            if (!ext.exists() && !ext.mkdirs()) return null;
            File nomedia = new File(ext, ".nomedia");
            if (!nomedia.exists()) {
                try {
                    nomedia.createNewFile();
                } catch (Exception ignored) {
                }
            }
            return ext;
        } catch (Exception e) {
            return null;
        }
    }

    private static String readText(File f) {
        try {
            InputStream in = new FileInputStream(f);
            try {
                return readStream(in);
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String readStream(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return new String(bo.toByteArray(), UTF8);
    }

    private static boolean writeAtomic(File target, String content) {
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(parent, target.getName() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(content.getBytes(UTF8));
            out.getFD().sync();
            out.close();
            if (!tmp.renameTo(target)) {
                target.delete();
                if (!tmp.renameTo(target)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
