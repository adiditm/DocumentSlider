package com.technodna.documentslider;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Bilingual English / Indonesian helper. Defaults to English ("en").
 */
public final class Lang {
    public static final String EN = "en";
    public static final String ID = "id";
    private static final String PREFS = "viewer";
    private static final String KEY = "lang";

    private static volatile String current;

    private Lang() {
    }

    public static String get(Context c) {
        String cur = current;
        if (cur != null) return cur;
        SharedPreferences sp = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        cur = ID.equals(sp.getString(KEY, EN)) ? ID : EN;
        current = cur;
        return cur;
    }

    public static boolean isId(Context c) {
        return ID.equals(get(c));
    }

    public static void set(Context c, String lang) {
        String norm = ID.equals(lang) ? ID : EN;
        current = norm;
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, norm).apply();
    }

    public static void reload(Context c) {
        current = null;
        get(c);
    }

    public static String toggle(Context c) {
        String next = isId(c) ? EN : ID;
        set(c, next);
        AppBackup.syncSettingsAsync(c);
        return next;
    }

    public static String t(Context c, String en, String id) {
        return isId(c) ? id : en;
    }
}
