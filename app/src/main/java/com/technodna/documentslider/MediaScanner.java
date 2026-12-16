package com.technodna.documentslider;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds images / PDFs: inside one folder, or everywhere on the device (like a gallery app). */
public final class MediaScanner {
    private MediaScanner() {
    }

    /** Supported files directly inside dir, sorted by name. */
    public static List<MediaItem> listFolder(File dir) {
        List<MediaItem> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (f.isFile() && MediaItem.isSupportedName(f.getName())) out.add(MediaItem.fromFile(f));
        }
        Collections.sort(out, MediaItem.BY_NAME);
        return out;
    }

    public static int countMedia(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int n = 0;
        for (File f : files) {
            if (f.isFile() && MediaItem.isSupportedName(f.getName())) n++;
        }
        return n;
    }

    /** Subfolders of dir (hidden ones skipped), sorted by name. */
    public static List<File> listSubfolders(File dir) {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (f.isDirectory() && !f.getName().startsWith(".")) out.add(f);
        }
        Collections.sort(out, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return MediaItem.naturalCompare(a.getName(), b.getName());
            }
        });
        return out;
    }

    /** Storage roots: internal storage plus any SD card / USB volume. Value = label. */
    public static Map<File, String> storageRoots(Context c) {
        Map<File, String> roots = new LinkedHashMap<>();
        File primary = Environment.getExternalStorageDirectory();
        roots.put(primary, Lang.t(c, "Internal storage", "Penyimpanan internal"));
        if (Build.VERSION.SDK_INT >= 19) {
            File[] dirs = c.getExternalFilesDirs(null);
            if (dirs != null) {
                for (File d : dirs) {
                    if (d == null) continue;
                    String p = d.getAbsolutePath();
                    int i = p.indexOf("/Android/data");
                    if (i > 0) {
                        File root = new File(p.substring(0, i));
                        if (!containsPath(roots, root)) roots.put(root, Lang.t(c, "SD Card / USB (", "Kartu SD / USB (") + root.getName() + ")");
                    }
                }
            }
        }
        File[] vols = new File("/storage").listFiles();
        if (vols != null) {
            for (File v : vols) {
                String n = v.getName();
                if (n.equals("emulated") || n.equals("self") || !v.isDirectory() || !v.canRead()) continue;
                if (!containsPath(roots, v)) roots.put(v, Lang.t(c, "SD Card / USB (", "Kartu SD / USB (") + n + ")");
            }
        }
        return roots;
    }

    private static boolean containsPath(Map<File, String> roots, File f) {
        for (File r : roots.keySet()) {
            if (r.getAbsolutePath().equals(f.getAbsolutePath())) return true;
        }
        return false;
    }

    /** All images and PDFs on the device. Uses MediaStore; deep=true additionally walks the file system. */
    public static List<MediaItem> scanAll(Context c, boolean deep) {
        Map<String, MediaItem> found = new LinkedHashMap<>();
        Cursor cur = null;
        try {
            Uri uri = MediaStore.Files.getContentUri("external");
            String sel = MediaStore.Files.FileColumns.MEDIA_TYPE + "=" + MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                    + " OR " + MediaStore.Files.FileColumns.MIME_TYPE + "='application/pdf'"
                    + " OR " + MediaStore.Files.FileColumns.DATA + " LIKE '%.pdf'"
                    + " OR " + MediaStore.Files.FileColumns.DATA + " LIKE '%.doc'"
                    + " OR " + MediaStore.Files.FileColumns.DATA + " LIKE '%.docx'";
            cur = c.getContentResolver().query(uri, new String[]{MediaStore.Files.FileColumns.DATA}, sel, null, null);
            if (cur != null) {
                while (cur.moveToNext()) {
                    String path = cur.getString(0);
                    if (path == null || path.contains("/.")) continue;
                    File f = new File(path);
                    if (!f.isFile() || !MediaItem.isSupportedName(f.getName())) continue;
                    found.put(path, MediaItem.fromFile(f));
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        if (deep) {
            Set<String> seen = new HashSet<>();
            for (File root : storageRoots(c).keySet()) walk(root, 0, found, seen);
        }
        return new ArrayList<>(found.values());
    }

    /** Every supported file inside dir and all its subfolders (complete, independent of MediaStore). */
    public static List<MediaItem> scanFolderTree(File dir) {
        Map<String, MediaItem> found = new LinkedHashMap<>();
        walk(dir, 1, found, new HashSet<String>()); // depth 1: do not skip a folder called "Android"
        return new ArrayList<>(found.values());
    }

    private static void walk(File dir, int depth, Map<String, MediaItem> out, Set<String> seen) {
        if (depth > 14) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth == 0 && n.equals("Android")) continue;
                walk(f, depth + 1, out, seen);
            } else if (MediaItem.isSupportedName(n)) {
                String p = f.getAbsolutePath();
                if (!out.containsKey(p)) out.put(p, MediaItem.fromFile(f));
            }
        }
    }
}
