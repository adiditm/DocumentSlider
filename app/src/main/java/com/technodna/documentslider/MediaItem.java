package com.technodna.documentslider;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.util.Comparator;
import java.util.Locale;

/** One image or PDF document. Identified by its uri string. */
public final class MediaItem {
    public final String uri;
    public final String name;
    public final String folder;
    public final boolean pdf;
    public final long modified;

    public MediaItem(String uri, String name, String folder, boolean pdf, long modified) {
        this.uri = uri;
        this.name = name;
        this.folder = folder == null ? "" : folder;
        this.pdf = pdf;
        this.modified = modified;
    }

    public Uri uriObj() {
        return Uri.parse(uri);
    }

    public static boolean isPdfName(String n) {
        return n != null && n.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    public static boolean isImageName(String n) {
        if (n == null) return false;
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".gif")
                || l.endsWith(".webp") || l.endsWith(".bmp") || l.endsWith(".heic") || l.endsWith(".heif");
    }

    public static boolean isSupportedName(String n) {
        return isPdfName(n) || isImageName(n);
    }

    public static MediaItem fromFile(File f) {
        return new MediaItem(Uri.fromFile(f).toString(), f.getName(),
                f.getParent(), isPdfName(f.getName()), f.lastModified());
    }

    public static MediaItem fromUri(Context c, Uri u) {
        if ("file".equals(u.getScheme()) && u.getPath() != null) {
            return fromFile(new File(u.getPath()));
        }
        String name = null;
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cur != null && cur.moveToFirst()) name = cur.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        if (name == null) name = u.getLastPathSegment() == null ? "dokumen" : u.getLastPathSegment();
        String type = null;
        try {
            type = c.getContentResolver().getType(u);
        } catch (Exception ignored) {
        }
        boolean pdf = isPdfName(name) || "application/pdf".equals(type);
        return new MediaItem(u.toString(), name, "", pdf, 0);
    }

    /** Case-insensitive natural ordering: "img2" sorts before "img10". */
    public static final Comparator<MediaItem> BY_NAME = new Comparator<MediaItem>() {
        @Override
        public int compare(MediaItem a, MediaItem b) {
            return naturalCompare(a.name, b.name);
        }
    };

    public static final Comparator<MediaItem> BY_FOLDER_THEN_NAME = new Comparator<MediaItem>() {
        @Override
        public int compare(MediaItem a, MediaItem b) {
            int c = naturalCompare(a.folder, b.folder);
            return c != 0 ? c : naturalCompare(a.name, b.name);
        }
    };

    public static int naturalCompare(String a, String b) {
        int i = 0, j = 0;
        int la = a.length(), lb = b.length();
        while (i < la && j < lb) {
            char ca = a.charAt(i), cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int si = i, sj = j;
                while (si < la && a.charAt(si) == '0') si++;
                while (sj < lb && b.charAt(sj) == '0') sj++;
                int ei = si, ej = sj;
                while (ei < la && Character.isDigit(a.charAt(ei))) ei++;
                while (ej < lb && Character.isDigit(b.charAt(ej))) ej++;
                int lenA = ei - si, lenB = ej - sj;
                if (lenA != lenB) return lenA < lenB ? -1 : 1;
                for (int k = 0; k < lenA; k++) {
                    char x = a.charAt(si + k), y = b.charAt(sj + k);
                    if (x != y) return x < y ? -1 : 1;
                }
                i = ei;
                j = ej;
            } else {
                char x = Character.toLowerCase(ca), y = Character.toLowerCase(cb);
                if (x != y) return x < y ? -1 : 1;
                i++;
                j++;
            }
        }
        if (la - i != lb - j) return (la - i) < (lb - j) ? -1 : 1;
        return a.compareTo(b);
    }
}
