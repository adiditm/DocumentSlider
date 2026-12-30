package com.technodna.documentslider;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.IOException;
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
                        if (!containsPath(roots, root) && isValidRemovableRoot(root)) {
                            roots.put(root, Lang.t(c, "SD Card / USB (", "Kartu SD / USB (") + root.getName() + ")");
                        }
                    }
                }
            }
        }
        File[] vols = new File("/storage").listFiles();
        if (vols != null) {
            for (File v : vols) {
                String n = v.getName();
                if (n.equals("emulated") || n.equals("self") || n.equals("enc_emulated")) continue;
                if (!containsPath(roots, v) && isValidRemovableRoot(v)) {
                    roots.put(v, Lang.t(c, "SD Card / USB (", "Kartu SD / USB (") + n + ")");
                }
            }
        }
        return roots;
    }

    private static boolean containsPath(Map<File, String> roots, File f) {
        String abs = f.getAbsolutePath();
        String canon = canonicalPath(f);
        for (File r : roots.keySet()) {
            if (r.getAbsolutePath().equals(abs) || canonicalPath(r).equals(canon)) return true;
        }
        return false;
    }

    private static String canonicalPath(File f) {
        try {
            return f.getCanonicalPath();
        } catch (IOException e) {
            return f.getAbsolutePath();
        }
    }

    private static boolean isSymlink(File f) {
        try {
            File parent = f.getParentFile();
            File canon = parent == null ? f.getCanonicalFile()
                    : new File(parent.getCanonicalFile(), f.getName());
            return !canon.getCanonicalFile().equals(canon.getAbsoluteFile());
        } catch (IOException e) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean isValidRemovableRoot(File dir) {
        if (dir == null || !dir.isDirectory() || !dir.canRead() || isSymlink(dir)) return false;
        if (Build.VERSION.SDK_INT >= 21 && Environment.isExternalStorageEmulated(dir)) return false;
        String state = null;
        if (Build.VERSION.SDK_INT >= 21) {
            state = Environment.getExternalStorageState(dir);
        } else if (Build.VERSION.SDK_INT >= 19) {
            state = Environment.getStorageState(dir);
        }
        if (state != null && !Environment.MEDIA_MOUNTED.equals(state)
                && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(state)
                && !Environment.MEDIA_UNKNOWN.equals(state)) {
            return false;
        }
        File[] children = dir.listFiles();
        if (children == null) return false;
        long total = dir.getTotalSpace();
        if (total <= 0) return false;
        if (Environment.MEDIA_UNKNOWN.equals(state) && children.length == 0) {
            File parent = dir.getParentFile();
            if (parent != null && total == parent.getTotalSpace()) return false;
        }
        return true;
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
        if (depth > 14 || !seen.add(canonicalPath(dir))) return;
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
