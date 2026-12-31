package com.technodna.documentslider;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Albums persisted as JSON in app-private storage.
 * The order of Album.items IS the manual order (index 0 = first slide).
 */
public final class AlbumStore {
    public static final class Album {
        public String id;
        public String name;
        public final List<MediaItem> items = new ArrayList<>();
    }

    private static AlbumStore inst;

    public static synchronized AlbumStore get(Context c) {
        if (inst == null) inst = new AlbumStore(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    private final File file;
    private final List<Album> albums = new ArrayList<>();

    private AlbumStore(Context c) {
        ctx = c.getApplicationContext();
        file = new File(ctx.getFilesDir(), "albums.json");
        load();
    }

    public synchronized void reload() {
        albums.clear();
        load();
    }

    private void load() {
        if (!file.exists()) return;
        try {
            InputStream in = new FileInputStream(file);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONObject root = new JSONObject(bo.toString("UTF-8"));
            JSONArray arr = root.getJSONArray("albums");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Album a = new Album();
                a.id = o.getString("id");
                a.name = o.getString("name");
                JSONArray its = o.getJSONArray("items");
                for (int j = 0; j < its.length(); j++) {
                    JSONObject it = its.getJSONObject(j);
                    int kind = it.optInt("k", it.optBoolean("p", false)
                            ? MediaItem.KIND_PDF : MediaItem.kindOfName(it.getString("n")));
                    a.items.add(new MediaItem(it.getString("u"), it.getString("n"),
                            it.optString("f", ""), kind, 0, it.optString("m", "")));
                }
                albums.add(a);
            }
        } catch (Exception e) {
            // corrupt file: keep what we parsed
        }
    }

    private synchronized void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Album a : albums) {
                JSONObject o = new JSONObject();
                o.put("id", a.id);
                o.put("name", a.name);
                JSONArray its = new JSONArray();
                for (MediaItem m : a.items) {
                    JSONObject it = new JSONObject();
                    it.put("u", m.uri);
                    it.put("n", m.name);
                    it.put("f", m.folder);
                    it.put("p", m.pdf);
                    it.put("k", m.kind);
                    if (!m.mark.isEmpty()) it.put("m", m.mark);
                    its.put(it);
                }
                o.put("items", its);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("albums", arr);
            String payload = root.toString();
            File tmp = new File(file.getParentFile(), "albums.json.tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(payload.getBytes("UTF-8"));
            out.getFD().sync();
            out.close();
            if (!tmp.renameTo(file)) {
                file.delete();
                tmp.renameTo(file);
            }
            AppBackup.syncAlbumsAsync(ctx, payload);
        } catch (Exception ignored) {
        }
    }

    public synchronized List<Album> all() {
        return new ArrayList<>(albums);
    }

    public synchronized Album find(String id) {
        for (Album a : albums) if (a.id.equals(id)) return a;
        return null;
    }

    public synchronized Album create(String name) {
        Album a = new Album();
        a.id = UUID.randomUUID().toString();
        a.name = name;
        albums.add(a);
        save();
        return a;
    }

    public synchronized void rename(String id, String name) {
        Album a = find(id);
        if (a != null) {
            a.name = name;
            save();
        }
    }

    public synchronized void delete(String id) {
        Album a = find(id);
        if (a != null) {
            albums.remove(a);
            save();
        }
    }

    /** Appends items at the end, skipping ones already in the album. Returns number added. */
    public synchronized int addItems(String id, List<MediaItem> items) {
        Album a = find(id);
        if (a == null) return 0;
        Set<String> have = new HashSet<>();
        for (MediaItem m : a.items) have.add(m.uri);
        int added = 0;
        for (MediaItem m : items) {
            if (have.add(m.uri)) {
                a.items.add(m);
                added++;
            }
        }
        if (added > 0) save();
        return added;
    }

    /** Replaces the album content, i.e. stores a new manual order. */
    public synchronized void setItems(String id, List<MediaItem> items) {
        Album a = find(id);
        if (a == null) return;
        a.items.clear();
        a.items.addAll(items);
        save();
    }

    /** Updates the user text mark on all items matching {@code uris} in the given album. */
    public synchronized void setItemsMark(String id, Set<String> uris, String mark) {
        Album a = find(id);
        if (a == null || uris == null || uris.isEmpty()) return;
        boolean changed = false;
        for (int i = 0; i < a.items.size(); i++) {
            MediaItem m = a.items.get(i);
            if (uris.contains(m.uri)) {
                MediaItem updated = m.withMark(mark);
                if (!updated.mark.equals(m.mark)) {
                    a.items.set(i, updated);
                    changed = true;
                }
            }
        }
        if (changed) save();
    }
}
