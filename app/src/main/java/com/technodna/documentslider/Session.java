package com.technodna.documentslider;

import java.util.ArrayList;
import java.util.List;

/** Hands the slide list to the viewer without squeezing thousands of URIs through an Intent. */
public final class Session {
    public static List<MediaItem> items = new ArrayList<>();
    public static String title = "";

    private Session() {
    }

    public static void set(List<MediaItem> list, String t) {
        items = new ArrayList<>(list);
        title = t == null ? "" : t;
    }
}
