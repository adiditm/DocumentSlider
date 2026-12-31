package com.technodna.documentslider;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.util.Comparator;
import java.util.Locale;

/** One image, PDF or Word document. Identified by its uri string. */
public final class MediaItem {
    public static final int KIND_IMAGE = 1;
    public static final int KIND_PDF = 2;
    public static final int KIND_DOC = 4;
    public static final int KIND_ALL = KIND_IMAGE | KIND_PDF | KIND_DOC;

    public final String uri;
    public final String name;
    public final String folder;
    public final int kind;
    public final boolean pdf;
    public final boolean doc;
    public final long modified;
    public final String mark;

    public MediaItem(String uri, String name, String folder, int kind, long modified) {
        this(uri, name, folder, kind, modified, "");
    }

    public MediaItem(String uri, String name, String folder, int kind, long modified, String mark) {
        this.uri = uri;
        this.name = name;
        this.folder = folder == null ? "" : folder;
        this.kind = kind;
        this.pdf = kind == KIND_PDF;
        this.doc = kind == KIND_DOC;
        this.modified = modified;
        this.mark = mark == null ? "" : mark.trim();
    }

    public MediaItem withMark(String mark) {
        return new MediaItem(uri, name, folder, kind, modified, mark);
    }

    public Uri uriObj() {
        return Uri.parse(uri);
    }

    public static boolean isPdfName(String n) {
        return n != null && n.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    public static boolean isDocName(String n) {
        if (n == null) return false;
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".docx") || l.endsWith(".doc");
    }

    public static boolean isImageName(String n) {
        if (n == null) return false;
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".gif")
                || l.endsWith(".webp") || l.endsWith(".bmp") || l.endsWith(".heic") || l.endsWith(".heif");
    }

    /** Word lock/temp files ("~$report.docx") are not real documents. */
    public static boolean isSupportedName(String n) {
        if (n == null || n.startsWith("~$")) return false;
        return isPdfName(n) || isImageName(n) || isDocName(n);
    }

    public static int kindOfName(String n) {
        if (isPdfName(n)) return KIND_PDF;
        if (isDocName(n)) return KIND_DOC;
        return KIND_IMAGE;
    }

    public static MediaItem fromFile(File f) {
        return new MediaItem(Uri.fromFile(f).toString(), f.getName(),
                f.getParent(), kindOfName(f.getName()), f.lastModified());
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
        if (name == null) name = u.getLastPathSegment() == null ? Lang.t(c, "document", "dokumen") : u.getLastPathSegment();
        String type = null;
        try {
            type = c.getContentResolver().getType(u);
        } catch (Exception ignored) {
        }
        int kind = kindOfName(name);
        if (kind == KIND_IMAGE && type != null) {
            if (type.equals("application/pdf")) kind = KIND_PDF;
            else if (type.equals("application/msword")
                    || type.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) {
                kind = KIND_DOC;
            }
        }
        return new MediaItem(u.toString(), name, "", kind, 0);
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
