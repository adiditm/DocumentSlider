package com.technodna.documentslider;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Non-destructive per-document annotation storage in app-private storage (annotations/<sha256>.json).
 * Coordinates are normalized [0..1] relative to the document or page content box.
 */
public final class AnnotationStore {
    public static final class Stroke {
        public int color;
        public float width;
        public final List<float[]> points = new ArrayList<>();

        public Stroke() {
        }

        public Stroke(int color, float width) {
            this.color = color;
            this.width = width;
        }

        public Stroke copy() {
            Stroke s = new Stroke(color, width);
            for (float[] pt : points) s.points.add(new float[]{pt[0], pt[1]});
            return s;
        }
    }

    private static AnnotationStore inst;

    public static synchronized AnnotationStore get(Context c) {
        if (inst == null) inst = new AnnotationStore(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    private final File dir;
    private final Map<String, Map<Integer, List<Stroke>>> cache = new HashMap<>();
    private final ExecutorService saveExec = Executors.newSingleThreadExecutor();

    private AnnotationStore(Context c) {
        ctx = c.getApplicationContext();
        dir = new File(ctx.getFilesDir(), "annotations");
    }

    public synchronized void reload() {
        cache.clear();
    }

    public synchronized List<Stroke> getStrokes(String docKey, int page) {
        if (docKey == null || docKey.isEmpty()) return new ArrayList<>();
        Map<Integer, List<Stroke>> doc = ensureLoaded(docKey);
        List<Stroke> list = doc.get(page);
        if (list == null || list.isEmpty()) return new ArrayList<>();
        List<Stroke> out = new ArrayList<>(list.size());
        for (Stroke s : list) out.add(s.copy());
        return out;
    }

    public synchronized void addStroke(String docKey, int page, Stroke stroke) {
        if (docKey == null || docKey.isEmpty() || stroke == null || stroke.points.isEmpty()) return;
        Map<Integer, List<Stroke>> doc = ensureLoaded(docKey);
        List<Stroke> list = doc.get(page);
        if (list == null) {
            list = new ArrayList<>();
            doc.put(page, list);
        }
        list.add(stroke.copy());
        scheduleSave(docKey, doc);
    }

    public synchronized boolean undo(String docKey, int page) {
        if (docKey == null || docKey.isEmpty()) return false;
        Map<Integer, List<Stroke>> doc = ensureLoaded(docKey);
        List<Stroke> list = doc.get(page);
        if (list == null || list.isEmpty()) return false;
        list.remove(list.size() - 1);
        if (list.isEmpty()) doc.remove(page);
        scheduleSave(docKey, doc);
        return true;
    }

    public synchronized boolean clear(String docKey, int page) {
        if (docKey == null || docKey.isEmpty()) return false;
        Map<Integer, List<Stroke>> doc = ensureLoaded(docKey);
        List<Stroke> list = doc.remove(page);
        if (list == null || list.isEmpty()) return false;
        scheduleSave(docKey, doc);
        return true;
    }

    public synchronized boolean hasStrokes(String docKey, int page) {
        if (docKey == null || docKey.isEmpty()) return false;
        Map<Integer, List<Stroke>> doc = ensureLoaded(docKey);
        List<Stroke> list = doc.get(page);
        return list != null && !list.isEmpty();
    }

    /** Rotates normalized [0..1] annotation coordinates clockwise by {@code deltaDeg} (90/180/270). */
    public synchronized void rotateStrokes(String docKey, int pageOrAll, int deltaDeg) {
        int deg = ((deltaDeg % 360) + 360) % 360;
        if (docKey == null || docKey.isEmpty() || deg == 0) return;
        Map<Integer, List<Stroke>> doc = ensureLoaded(docKey);
        if (doc.isEmpty()) return;
        boolean changed = false;
        for (Map.Entry<Integer, List<Stroke>> e : doc.entrySet()) {
            if (pageOrAll >= 0 && e.getKey() != pageOrAll) continue;
            List<Stroke> list = e.getValue();
            if (list == null || list.isEmpty()) continue;
            for (Stroke s : list) {
                for (float[] pt : s.points) {
                    float x = pt[0], y = pt[1];
                    if (deg == 90) {
                        pt[0] = clamp01(1f - y);
                        pt[1] = clamp01(x);
                    } else if (deg == 180) {
                        pt[0] = clamp01(1f - x);
                        pt[1] = clamp01(1f - y);
                    } else if (deg == 270) {
                        pt[0] = clamp01(y);
                        pt[1] = clamp01(1f - x);
                    }
                }
            }
            changed = true;
        }
        if (changed) scheduleSave(docKey, doc);
    }

    private Map<Integer, List<Stroke>> ensureLoaded(String docKey) {
        Map<Integer, List<Stroke>> doc = cache.get(docKey);
        if (doc != null) return doc;
        doc = loadFromDisk(docKey);
        cache.put(docKey, doc);
        return doc;
    }

    private File fileFor(String docKey) {
        return new File(dir, sha256Hex(docKey) + ".json");
    }

    private Map<Integer, List<Stroke>> loadFromDisk(String docKey) {
        Map<Integer, List<Stroke>> pages = new HashMap<>();
        File f = fileFor(docKey);
        if (!f.exists()) return pages;
        try {
            InputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONObject root = new JSONObject(bo.toString("UTF-8"));
            JSONObject pagesObj = root.optJSONObject("pages");
            if (pagesObj == null) return pages;
            Iterator<String> keys = pagesObj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                int pageIdx;
                try {
                    pageIdx = Integer.parseInt(k);
                } catch (Exception e) {
                    continue;
                }
                JSONArray arr = pagesObj.optJSONArray(k);
                if (arr == null) continue;
                List<Stroke> list = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject so = arr.optJSONObject(i);
                    Stroke s = strokeFromJsonObject(so);
                    if (s != null) list.add(s);
                }
                if (!list.isEmpty()) pages.put(pageIdx, list);
            }
        } catch (Exception ignored) {
        }
        return pages;
    }

    private void scheduleSave(final String docKey, Map<Integer, List<Stroke>> doc) {
        final File target = fileFor(docKey);
        if (doc.isEmpty()) {
            saveExec.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (target.exists()) target.delete();
                    } catch (Exception ignored) {
                    }
                }
            });
            AppBackup.syncAnnotationFileAsync(ctx, target.getName(), null);
            return;
        }
        final String payload;
        try {
            JSONObject root = new JSONObject();
            root.put("doc", docKey);
            JSONObject pagesObj = new JSONObject();
            for (Map.Entry<Integer, List<Stroke>> entry : doc.entrySet()) {
                if (entry.getValue() == null || entry.getValue().isEmpty()) continue;
                pagesObj.put(String.valueOf(entry.getKey()), toJsonArray(entry.getValue()));
            }
            root.put("pages", pagesObj);
            payload = root.toString();
        } catch (Exception e) {
            return;
        }
        saveExec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!dir.exists()) dir.mkdirs();
                    File tmp = new File(dir, target.getName() + ".tmp");
                    FileOutputStream out = new FileOutputStream(tmp);
                    out.write(payload.getBytes(Charset.forName("UTF-8")));
                    out.getFD().sync();
                    out.close();
                    if (!tmp.renameTo(target)) {
                        target.delete();
                        tmp.renameTo(target);
                    }
                } catch (Exception ignored) {
                }
            }
        });
        AppBackup.syncAnnotationFileAsync(ctx, target.getName(), payload);
    }

    public static JSONArray toJsonArray(List<Stroke> strokes) {
        JSONArray arr = new JSONArray();
        if (strokes == null) return arr;
        for (Stroke s : strokes) {
            if (s == null || s.points.isEmpty()) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("c", colorToHex(s.color));
                o.put("w", s.width);
                JSONArray pts = new JSONArray();
                for (float[] pt : s.points) {
                    JSONArray p = new JSONArray();
                    p.put(Math.round(pt[0] * 100000f) / 100000f);
                    p.put(Math.round(pt[1] * 100000f) / 100000f);
                    pts.put(p);
                }
                o.put("p", pts);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr;
    }

    public static Stroke strokeFromJson(String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            return strokeFromJsonObject(new JSONObject(json));
        } catch (Exception e) {
            return null;
        }
    }

    private static Stroke strokeFromJsonObject(JSONObject o) {
        if (o == null) return null;
        JSONArray pts = o.optJSONArray("p");
        if (pts == null || pts.length() == 0) return null;
        int color = hexToColor(o.optString("c", "#FFE53935"));
        float width = (float) o.optDouble("w", 0.007);
        if (width <= 0f) width = 0.007f;
        Stroke s = new Stroke(color, width);
        for (int i = 0; i < pts.length(); i++) {
            JSONArray pt = pts.optJSONArray(i);
            if (pt == null || pt.length() < 2) continue;
            float x = clamp01((float) pt.optDouble(0, 0));
            float y = clamp01((float) pt.optDouble(1, 0));
            s.points.add(new float[]{x, y});
        }
        return s.points.isEmpty() ? null : s;
    }

    public static String colorToHex(int color) {
        return String.format(Locale.ROOT, "#%08X", color);
    }

    public static int hexToColor(String hex) {
        if (hex == null || hex.isEmpty()) return 0xFFE53935;
        try {
            String h = hex.trim();
            if (!h.startsWith("#")) h = "#" + h;
            return Color.parseColor(h);
        } catch (Exception e) {
            return 0xFFE53935;
        }
    }

    public static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    /**
     * Renders a single stroke onto canvas.
     * When matrix != null, points are mapped as (nx * dw, ny * dh) through matrix, with viewScale = matrixScale.
     * When matrix == null, points are mapped directly as (nx * dw, ny * dh) in view space (viewScale = 1).
     */
    public static void drawStroke(Canvas canvas, Stroke s, float dw, float dh,
                                  Matrix matrix, float viewScale, Paint paint, Path path, float[] ptBuf) {
        if (s == null || s.points.isEmpty() || dw <= 0f || dh <= 0f) return;
        float pxWidth = Math.max(1.5f, s.width * Math.min(dw, dh) * viewScale);
        paint.setColor(s.color);

        int n = s.points.size();
        if (n == 1) {
            float[] p0 = s.points.get(0);
            ptBuf[0] = p0[0] * dw;
            ptBuf[1] = p0[1] * dh;
            if (matrix != null) matrix.mapPoints(ptBuf, 0, ptBuf, 0, 1);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(ptBuf[0], ptBuf[1], pxWidth * 0.5f, paint);
            return;
        }

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(pxWidth);
        path.reset();

        float[] first = s.points.get(0);
        ptBuf[0] = first[0] * dw;
        ptBuf[1] = first[1] * dh;
        if (matrix != null) matrix.mapPoints(ptBuf, 0, ptBuf, 0, 1);
        float prevX = ptBuf[0], prevY = ptBuf[1];
        path.moveTo(prevX, prevY);

        for (int i = 1; i < n; i++) {
            float[] p = s.points.get(i);
            ptBuf[0] = p[0] * dw;
            ptBuf[1] = p[1] * dh;
            if (matrix != null) matrix.mapPoints(ptBuf, 0, ptBuf, 0, 1);
            float x = ptBuf[0], y = ptBuf[1];
            float mx = (prevX + x) * 0.5f;
            float my = (prevY + y) * 0.5f;
            path.quadTo(prevX, prevY, mx, my);
            prevX = x;
            prevY = y;
        }
        path.lineTo(prevX, prevY);
        canvas.drawPath(path, paint);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(input.getBytes(Charset.forName("UTF-8")));
            StringBuilder sb = new StringBuilder(dig.length * 2);
            for (byte b : dig) {
                int v = b & 0xFF;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
