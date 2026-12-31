package com.technodna.documentslider;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/**
 * Permanently rotates images and PDF documents on disk.
 * <ul>
 * <li>Images are decoded (respecting existing EXIF), rotated clockwise, and saved back atomically.</li>
 * <li>PDFs are rotated losslessly by appending an incremental update with updated /Rotate entries
 * (preserving vector text/graphics and original bytes; supports classic xref and PDF 1.5+ /XRef streams).</li>
 * </ul>
 */
public final class MediaRotator {
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    private static final int MAX_PDF_BYTES = 96 * 1024 * 1024;

    private MediaRotator() {
    }

    public static boolean canRotate(MediaItem item) {
        return item != null && !item.doc;
    }

    /**
     * Permanently rotates {@code item} clockwise by {@code deltaDeg} (90/180/270) on disk.
     * For PDFs, {@code pageOrAll < 0} rotates every page; {@code pageOrAll >= 0} rotates only that 0-based page.
     */
    public static void rotate(Context c, MediaItem item, int pageOrAll, int deltaDeg) throws IOException {
        int deg = ((deltaDeg % 360) + 360) % 360;
        if (deg == 0) return;
        if (item == null || item.doc) {
            throw new IOException(Lang.t(c, "Word documents cannot be rotated", "Dokumen Word tidak bisa diputar"));
        }

        Uri uri = item.uriObj();
        File targetFile = resolveFile(c, uri);
        if (item.pdf) {
            PdfDoc.releaseCache();
            rotatePdf(c, uri, targetFile, pageOrAll, deg);
        } else {
            rotateImage(c, uri, targetFile, item.name, deg);
        }

        ThumbLoader.get(c).evictUri(item.uri);
        AnnotationStore.get(c).rotateStrokes(item.uri, item.pdf ? pageOrAll : -1, deg);
    }

    private static void rotateImage(Context c, Uri uri, File targetFile, String name, int deg) throws IOException {
        Bitmap src = decodeForRotation(c, uri);
        if (src == null) {
            throw new IOException(Lang.t(c, "Cannot decode image", "Tidak dapat membaca gambar"));
        }
        Bitmap rotated;
        try {
            Matrix m = new Matrix();
            m.postRotate(deg);
            rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        } catch (OutOfMemoryError oom) {
            src.recycle();
            throw new IOException(Lang.t(c, "Not enough memory to rotate image", "Memori tidak cukup untuk memutar gambar"));
        }
        if (rotated != src) src.recycle();

        Bitmap.CompressFormat fmt = compressFormatFor(name);
        int quality = fmt == Bitmap.CompressFormat.PNG ? 100 : 95;
        String mime = fmt == Bitmap.CompressFormat.PNG ? "image/png"
                : (fmt == Bitmap.CompressFormat.JPEG ? "image/jpeg" : "image/webp");

        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (!rotated.compress(fmt, quality, bos)) {
                throw new IOException("Image encode failed");
            }
            writeOutputBytes(c, uri, targetFile, bos.toByteArray(), mime);
        } finally {
            if (!rotated.isRecycled()) rotated.recycle();
        }
    }

    private static Bitmap decodeForRotation(Context c, Uri uri) throws IOException {
        int sample = 1;
        for (int attempt = 0; attempt < 4; attempt++) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException("Cannot open input stream");
            try {
                Bitmap b = BitmapFactory.decodeStream(in, null, o);
                if (b != null) return ThumbLoader.applyExif(uri, b);
            } catch (OutOfMemoryError oom) {
                sample *= 2;
            } finally {
                in.close();
            }
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private static Bitmap.CompressFormat compressFormatFor(String name) {
        String l = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (l.endsWith(".png")) return Bitmap.CompressFormat.PNG;
        if (l.endsWith(".webp")) return Bitmap.CompressFormat.WEBP;
        return Bitmap.CompressFormat.JPEG;
    }

    private static void rotatePdf(Context c, Uri uri, File targetFile, int pageOrAll, int deg) throws IOException {
        byte[] orig = readBytes(c, uri, targetFile);
        byte[] updated = PdfPatcher.rotate(orig, pageOrAll, deg);
        writeOutputBytes(c, uri, targetFile, updated, "application/pdf");
    }

    private static byte[] readBytes(Context c, Uri uri, File targetFile) throws IOException {
        InputStream in = targetFile != null && targetFile.isFile()
                ? new FileInputStream(targetFile)
                : c.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("Cannot open file");
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_PDF_BYTES) throw new IOException("PDF file is too large");
                bo.write(buf, 0, n);
            }
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeOutputBytes(Context c, Uri uri, File targetFile, byte[] data, String mime) throws IOException {
        if (targetFile != null) {
            File parent = targetFile.getParentFile();
            if (parent == null) throw new IOException("Missing parent directory");
            File tmp = new File(parent, "." + targetFile.getName() + ".rot.tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
                fos.flush();
                try {
                    fos.getFD().sync();
                } catch (Exception ignored) {
                }
            } catch (IOException e) {
                if (tmp.exists()) tmp.delete();
                throw e;
            }
            if (!tmp.renameTo(targetFile)) {
                // Rename may fail on some filesystems if target exists; fall back to direct overwrite
                try (FileOutputStream fos = new FileOutputStream(targetFile, false)) {
                    fos.write(data);
                    fos.flush();
                } finally {
                    tmp.delete();
                }
            }
            MediaScannerConnection.scanFile(c.getApplicationContext(),
                    new String[]{targetFile.getAbsolutePath()},
                    new String[]{mime}, null);
            return;
        }

        OutputStream out = Build.VERSION.SDK_INT >= 19
                ? c.getContentResolver().openOutputStream(uri, "wt")
                : c.getContentResolver().openOutputStream(uri);
        if (out == null) throw new IOException("Cannot open destination for writing");
        try {
            out.write(data);
            out.flush();
        } finally {
            out.close();
        }
    }

    private static File resolveFile(Context c, Uri u) {
        if (u == null) return null;
        if ("file".equals(u.getScheme()) && u.getPath() != null) {
            return new File(u.getPath());
        }
        if ("content".equals(u.getScheme())) {
            if ("com.android.externalstorage.documents".equals(u.getAuthority())) {
                String seg = u.getLastPathSegment();
                if (seg != null) {
                    int idx = seg.indexOf(':');
                    if (idx > 0) {
                        String vol = seg.substring(0, idx), rel = seg.substring(idx + 1);
                        File base = "primary".equals(vol)
                                ? Environment.getExternalStorageDirectory()
                                : new File("/storage/" + vol);
                        File f = new File(base, rel);
                        if (f.isFile()) return f;
                    }
                }
            }
            Cursor cur = null;
            try {
                cur = c.getContentResolver().query(u, new String[]{MediaStore.MediaColumns.DATA}, null, null, null);
                if (cur != null && cur.moveToFirst()) {
                    String p = cur.getString(0);
                    if (p != null) {
                        File f = new File(p);
                        if (f.isFile()) return f;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (cur != null) cur.close();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ PDF lossless incremental /Rotate patcher

    static final class PdfPatcher {
        private final byte[] bytes;
        private final String text;
        private final Map<Integer, Integer> objOffsets = new HashMap<>();
        private final Map<Integer, int[]> compressedObjs = new HashMap<>();
        private final Map<Integer, byte[]> objStmCache = new HashMap<>();
        private int rootObjNum = -1;
        private int prevSize = 0;
        private long lastXrefOffset = -1;
        private boolean lastIsXRefStream = false;

        private PdfPatcher(byte[] bytes) {
            this.bytes = bytes;
            this.text = new String(bytes, LATIN1);
        }

        static byte[] rotate(byte[] pdfBytes, int pageOrAll, int deltaDeg) throws IOException {
            PdfPatcher p = new PdfPatcher(pdfBytes);
            p.parseXrefChain();
            List<PageInfo> pages = p.collectPages();
            if (pages.isEmpty()) throw new IOException("No PDF pages found");

            List<PageInfo> targets = new ArrayList<>();
            if (pageOrAll < 0) {
                targets.addAll(pages);
            } else if (pageOrAll < pages.size()) {
                targets.add(pages.get(pageOrAll));
            } else {
                throw new IOException("Page index out of range");
            }
            return p.buildIncrementalUpdate(targets, deltaDeg);
        }

        private void parseXrefChain() throws IOException {
            int tailSearchStart = Math.max(0, text.length() - 2048);
            int sx = text.lastIndexOf("startxref");
            if (sx < 0) throw new IOException("Invalid PDF: missing startxref");
            if (sx < tailSearchStart) sx = text.lastIndexOf("startxref");
            int pos = skipWs(text, sx + "startxref".length());
            int endNum = readIntEnd(text, pos);
            if (endNum <= pos) throw new IOException("Invalid PDF: bad startxref offset");
            lastXrefOffset = Long.parseLong(text.substring(pos, endNum));

            long cur = lastXrefOffset;
            boolean first = true;
            Set<Long> visited = new HashSet<>();
            while (cur > 0 && cur < bytes.length && visited.add(cur)) {
                int p = skipWs(text, (int) cur);
                if (text.startsWith("xref", p)) {
                    if (first) lastIsXRefStream = false;
                    cur = parseClassicXref(p);
                } else {
                    if (first) lastIsXRefStream = true;
                    cur = parseXrefStream(p);
                }
                first = false;
            }
            if (rootObjNum <= 0) throw new IOException("Invalid PDF: missing /Root");
        }

        private long parseClassicXref(int p) throws IOException {
            p = skipWs(text, p + 4); // skip "xref"
            while (p < text.length() && !text.startsWith("trailer", p)) {
                int s1 = readIntEnd(text, p);
                if (s1 <= p) break;
                int firstObj = Integer.parseInt(text.substring(p, s1));
                p = skipWs(text, s1);
                int s2 = readIntEnd(text, p);
                if (s2 <= p) break;
                int count = Integer.parseInt(text.substring(p, s2));
                p = skipWs(text, s2);
                for (int i = 0; i < count; i++) {
                    int offEnd = readIntEnd(text, p);
                    long off = Long.parseLong(text.substring(p, offEnd));
                    p = skipWs(text, offEnd);
                    int genEnd = readIntEnd(text, p);
                    p = skipWs(text, genEnd);
                    char kind = p < text.length() ? text.charAt(p) : 'f';
                    if (p < text.length()) p++;
                    p = skipWs(text, p);
                    int objNum = firstObj + i;
                    if (kind == 'n' && off > 0 && !objOffsets.containsKey(objNum) && !compressedObjs.containsKey(objNum)) {
                        objOffsets.put(objNum, (int) off);
                    }
                }
            }
            int tr = text.indexOf("trailer", p);
            if (tr < 0) return -1;
            int dictStart = text.indexOf("<<", tr);
            if (dictStart < 0) return -1;
            int dictEnd = findDictEnd(text, dictStart);
            if (dictEnd < 0) return -1;
            String trailer = text.substring(dictStart, dictEnd);
            if (hasTopKey(trailer, "/Encrypt")) {
                throw new IOException("Encrypted PDF cannot be rotated");
            }
            if (rootObjNum <= 0) rootObjNum = extractRef(trailer, "/Root");
            int sz = extractInt(trailer, "/Size", -1);
            if (sz > prevSize) prevSize = sz;
            return extractInt(trailer, "/Prev", -1);
        }

        private long parseXrefStream(int p) throws IOException {
            int dictStart = text.indexOf("<<", p);
            if (dictStart < 0) throw new IOException("Invalid XRef stream");
            int dictEnd = findDictEnd(text, dictStart);
            if (dictEnd < 0) throw new IOException("Invalid XRef stream dict");
            String dict = text.substring(dictStart, dictEnd);
            if (hasTopKey(dict, "/Encrypt")) {
                throw new IOException("Encrypted PDF cannot be rotated");
            }
            if (rootObjNum <= 0) rootObjNum = extractRef(dict, "/Root");
            int sz = extractInt(dict, "/Size", -1);
            if (sz > prevSize) prevSize = sz;
            int len = extractInt(dict, "/Length", -1);
            if (len < 0) throw new IOException("Missing XRef /Length");

            int st = text.indexOf("stream", dictEnd);
            if (st < 0) throw new IOException("Missing XRef stream keyword");
            int dataStart = st + 6;
            if (dataStart < bytes.length && bytes[dataStart] == '\r') dataStart++;
            if (dataStart < bytes.length && bytes[dataStart] == '\n') dataStart++;
            byte[] raw = sliceStream(dataStart, len, dict);

            int[] w = extractIntArray(dict, "/W");
            if (w == null || w.length != 3) throw new IOException("Invalid XRef /W");
            int recSize = w[0] + w[1] + w[2];
            int[] idx = extractIntArray(dict, "/Index");
            if (idx == null || idx.length < 2) idx = new int[]{0, sz > 0 ? sz : (recSize > 0 ? raw.length / recSize : 0)};

            int pos = 0;
            for (int pair = 0; pair + 1 < idx.length && pos + recSize <= raw.length; pair += 2) {
                int startObj = idx[pair];
                int count = idx[pair + 1];
                for (int i = 0; i < count && pos + recSize <= raw.length; i++) {
                    long f0 = w[0] == 0 ? 1 : readUnsignedBE(raw, pos, w[0]);
                    long f1 = readUnsignedBE(raw, pos + w[0], w[1]);
                    long f2 = readUnsignedBE(raw, pos + w[0] + w[1], w[2]);
                    pos += recSize;
                    int objNum = startObj + i;
                    if (!objOffsets.containsKey(objNum) && !compressedObjs.containsKey(objNum)) {
                        if (f0 == 1 && f1 > 0) {
                            objOffsets.put(objNum, (int) f1);
                        } else if (f0 == 2) {
                            compressedObjs.put(objNum, new int[]{(int) f1, (int) f2});
                        }
                    }
                }
            }
            return extractInt(dict, "/Prev", -1);
        }

        private byte[] sliceStream(int dataStart, int len, String dict) throws IOException {
            if (dataStart + len > bytes.length) throw new IOException("Truncated PDF stream");
            byte[] raw = new byte[len];
            System.arraycopy(bytes, dataStart, raw, 0, len);
            if (dict.contains("/FlateDecode")) {
                raw = inflate(raw);
            }
            int pred = extractInt(dict, "/Predictor", 1);
            if (pred >= 10) {
                int cols = extractInt(dict, "/Columns", 1);
                raw = unfilterPng(raw, cols);
            }
            return raw;
        }

        private static byte[] inflate(byte[] in) throws IOException {
            Inflater inf = new Inflater();
            inf.setInput(in);
            ByteArrayOutputStream out = new ByteArrayOutputStream(in.length * 2);
            byte[] buf = new byte[8192];
            try {
                while (!inf.finished()) {
                    int n = inf.inflate(buf);
                    if (n == 0) {
                        if (inf.needsInput() || inf.needsDictionary()) break;
                    } else {
                        out.write(buf, 0, n);
                    }
                }
                return out.toByteArray();
            } catch (Exception e) {
                throw new IOException("PDF FlateDecode error", e);
            } finally {
                inf.end();
            }
        }

        private static byte[] unfilterPng(byte[] in, int cols) throws IOException {
            int stride = cols + 1;
            if (cols <= 0 || in.length % stride != 0) return in;
            int rows = in.length / stride;
            byte[] out = new byte[rows * cols];
            for (int r = 0; r < rows; r++) {
                int filter = in[r * stride] & 0xFF;
                int srcOff = r * stride + 1;
                int dstOff = r * cols;
                for (int c = 0; c < cols; c++) {
                    int x = in[srcOff + c] & 0xFF;
                    int a = c > 0 ? (out[dstOff + c - 1] & 0xFF) : 0;
                    int b = r > 0 ? (out[dstOff - cols + c] & 0xFF) : 0;
                    int upLeft = (r > 0 && c > 0) ? (out[dstOff - cols + c - 1] & 0xFF) : 0;
                    int val;
                    switch (filter) {
                        case 0:
                            val = x;
                            break;
                        case 1:
                            val = (x + a) & 0xFF;
                            break;
                        case 2:
                            val = (x + b) & 0xFF;
                            break;
                        case 3:
                            val = (x + ((a + b) >> 1)) & 0xFF;
                            break;
                        case 4:
                            val = (x + paeth(a, b, upLeft)) & 0xFF;
                            break;
                        default:
                            val = x;
                            break;
                    }
                    out[dstOff + c] = (byte) val;
                }
            }
            return out;
        }

        private static int paeth(int a, int b, int c) {
            int p = a + b - c;
            int pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
            if (pa <= pb && pa <= pc) return a;
            return pb <= pc ? b : c;
        }

        private String getDict(int objNum) throws IOException {
            Integer off = objOffsets.get(objNum);
            if (off != null) {
                int dStart = text.indexOf("<<", off);
                if (dStart < 0) throw new IOException("Missing object dict for " + objNum);
                int dEnd = findDictEnd(text, dStart);
                if (dEnd < 0) throw new IOException("Unterminated object dict for " + objNum);
                return text.substring(dStart, dEnd);
            }
            int[] comp = compressedObjs.get(objNum);
            if (comp != null) {
                return extractCompressedDict(comp[0], comp[1]);
            }
            throw new IOException("Object " + objNum + " not found in xref");
        }

        private String extractCompressedDict(int stmObjNum, int indexInStm) throws IOException {
            byte[] stm = objStmCache.get(stmObjNum);
            Integer stmOff = objOffsets.get(stmObjNum);
            if (stmOff == null) throw new IOException("ObjStm " + stmObjNum + " not found");
            int dStart = text.indexOf("<<", stmOff);
            int dEnd = findDictEnd(text, dStart);
            String dict = text.substring(dStart, dEnd);
            int n = extractInt(dict, "/N", 0);
            int first = extractInt(dict, "/First", 0);
            if (stm == null) {
                int len = extractInt(dict, "/Length", -1);
                int st = text.indexOf("stream", dEnd);
                int dataStart = st + 6;
                if (dataStart < bytes.length && bytes[dataStart] == '\r') dataStart++;
                if (dataStart < bytes.length && bytes[dataStart] == '\n') dataStart++;
                stm = sliceStream(dataStart, len, dict);
                objStmCache.put(stmObjNum, stm);
            }
            String stmTxt = new String(stm, LATIN1);
            String header = stmTxt.substring(0, Math.min(first, stmTxt.length()));
            ScannerTok tok = new ScannerTok(header);
            int[] rels = new int[n];
            for (int i = 0; i < n; i++) {
                tok.nextInt(); // objNum
                rels[i] = tok.nextInt();
            }
            int objStart = first + rels[indexInStm];
            int objEnd = (indexInStm + 1 < n) ? (first + rels[indexInStm + 1]) : stmTxt.length();
            String slice = stmTxt.substring(objStart, objEnd);
            int odStart = slice.indexOf("<<");
            int odEnd = findDictEnd(slice, odStart);
            return slice.substring(odStart, odEnd);
        }

        private List<PageInfo> collectPages() throws IOException {
            String catalog = getDict(rootObjNum);
            int pagesObj = extractRef(catalog, "/Pages");
            if (pagesObj <= 0) throw new IOException("Invalid PDF: missing /Pages");
            List<PageInfo> out = new ArrayList<>();
            walkPages(pagesObj, 0, out, new HashSet<Integer>());
            return out;
        }

        private void walkPages(int objNum, int inheritedRot, List<PageInfo> out, Set<Integer> seen) throws IOException {
            if (!seen.add(objNum)) return;
            String dict = getDict(objNum);
            int rot = extractTopInt(dict, "/Rotate", inheritedRot);
            rot = ((rot % 360) + 360) % 360;
            List<Integer> kids = extractKids(dict);
            if (!kids.isEmpty()) {
                for (int kid : kids) walkPages(kid, rot, out, seen);
            } else {
                out.add(new PageInfo(objNum, dict, rot));
            }
        }

        private byte[] buildIncrementalUpdate(List<PageInfo> targets, int deltaDeg) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length + targets.size() * 512 + 512);
            out.write(bytes);
            if (bytes.length == 0 || (bytes[bytes.length - 1] != '\n' && bytes[bytes.length - 1] != '\r')) {
                out.write('\n');
            }

            TreeMap<Integer, Integer> newOffsets = new TreeMap<>();
            int maxObj = Math.max(1, prevSize - 1);
            for (PageInfo pi : targets) {
                int newRot = ((pi.currentRot + deltaDeg) % 360 + 360) % 360;
                String newDict = setTopRotate(pi.dict, newRot);
                int off = out.size();
                newOffsets.put(pi.objNum, off);
                if (pi.objNum > maxObj) maxObj = pi.objNum;
                String objStr = pi.objNum + " 0 obj\n" + newDict + "\nendobj\n";
                out.write(objStr.getBytes(LATIN1));
            }

            int xrefOffset = out.size();
            if (!lastIsXRefStream) {
                int newSize = Math.max(prevSize, maxObj + 1);
                StringBuilder xr = new StringBuilder();
                xr.append("xref\n");
                xr.append("0 1\n0000000000 65535 f \n");
                for (Map.Entry<Integer, Integer> e : newOffsets.entrySet()) {
                    xr.append(e.getKey()).append(" 1\n");
                    xr.append(String.format(Locale.US, "%010d 00000 n \n", e.getValue()));
                }
                xr.append("trailer\n<< /Size ").append(newSize)
                        .append(" /Root ").append(rootObjNum).append(" 0 R")
                        .append(" /Prev ").append(lastXrefOffset).append(" >>\n");
                xr.append("startxref\n").append(xrefOffset).append("\n%%EOF\n");
                out.write(xr.toString().getBytes(LATIN1));
            } else {
                int xrefObjNum = Math.max(prevSize, maxObj + 1);
                int totalSize = xrefObjNum + 1;
                newOffsets.put(xrefObjNum, xrefOffset);

                ByteArrayOutputStream xstream = new ByteArrayOutputStream();
                StringBuilder indexArr = new StringBuilder("[");
                for (Map.Entry<Integer, Integer> e : newOffsets.entrySet()) {
                    if (indexArr.length() > 1) indexArr.append(' ');
                    indexArr.append(e.getKey()).append(" 1");
                    xstream.write(1); // type 1: uncompressed object
                    int v = e.getValue();
                    xstream.write((v >>> 24) & 0xFF);
                    xstream.write((v >>> 16) & 0xFF);
                    xstream.write((v >>> 8) & 0xFF);
                    xstream.write(v & 0xFF);
                    xstream.write(0);
                    xstream.write(0);
                }
                indexArr.append(']');
                byte[] sb = xstream.toByteArray();

                String hdr = xrefObjNum + " 0 obj\n<< /Type /XRef /Size " + totalSize
                        + " /Root " + rootObjNum + " 0 R"
                        + " /Prev " + lastXrefOffset
                        + " /W [1 4 2] /Index " + indexArr
                        + " /Length " + sb.length + " >>\nstream\n";
                out.write(hdr.getBytes(LATIN1));
                out.write(sb);
                String ftr = "\nendstream\nendobj\nstartxref\n" + xrefOffset + "\n%%EOF\n";
                out.write(ftr.getBytes(LATIN1));
            }
            return out.toByteArray();
        }

        private static final class PageInfo {
            final int objNum;
            final String dict;
            final int currentRot;

            PageInfo(int objNum, String dict, int currentRot) {
                this.objNum = objNum;
                this.dict = dict;
                this.currentRot = currentRot;
            }
        }

        // ---- PDF lexical helpers

        private static int skipWs(String s, int i) {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\f' || c == 0) i++;
                else break;
            }
            return i;
        }

        private static int readIntEnd(String s, int i) {
            if (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) i++;
            while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            return i;
        }

        private static long readUnsignedBE(byte[] b, int off, int len) {
            long v = 0;
            for (int i = 0; i < len; i++) v = (v << 8) | (b[off + i] & 0xFFL);
            return v;
        }

        private static int findDictEnd(String s, int start) {
            if (start < 0 || start + 1 >= s.length()) return -1;
            int depth = 0;
            int i = start;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '(') {
                    i = skipLiteralString(s, i);
                    continue;
                }
                if (c == '<') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '<') {
                        depth++;
                        i += 2;
                        continue;
                    }
                    i = skipHexString(s, i);
                    continue;
                }
                if (c == '>' && i + 1 < s.length() && s.charAt(i + 1) == '>') {
                    depth--;
                    i += 2;
                    if (depth == 0) return i;
                    continue;
                }
                i++;
            }
            return -1;
        }

        private static int skipLiteralString(String s, int i) {
            int p = 0;
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '\\') {
                    if (i < s.length()) i++;
                } else if (c == '(') {
                    p++;
                } else if (c == ')') {
                    p--;
                    if (p <= 0) return i;
                }
            }
            return i;
        }

        private static int skipHexString(String s, int i) {
            i++;
            while (i < s.length() && s.charAt(i++) != '>') {
            }
            return i;
        }

        private static boolean hasTopKey(String dict, String key) {
            return findTopKeyValueStart(dict, key) >= 0;
        }

        private static int findTopKeyValueStart(String dict, String key) {
            int depth = 0;
            int i = 0;
            while (i < dict.length()) {
                char c = dict.charAt(i);
                if (c == '(') {
                    i = skipLiteralString(dict, i);
                } else if (c == '<') {
                    if (i + 1 < dict.length() && dict.charAt(i + 1) == '<') {
                        depth++;
                        i += 2;
                    } else {
                        i = skipHexString(dict, i);
                    }
                } else if (c == '>' && i + 1 < dict.length() && dict.charAt(i + 1) == '>') {
                    depth--;
                    i += 2;
                } else if (depth == 1 && c == '/' && dict.startsWith(key, i)) {
                    int end = i + key.length();
                    if (end >= dict.length() || isDelimOrWs(dict.charAt(end))) {
                        return skipWs(dict, end);
                    }
                    i++;
                } else {
                    i++;
                }
            }
            return -1;
        }

        private static boolean isDelimOrWs(char c) {
            return c <= ' ' || c == '/' || c == '[' || c == ']' || c == '<' || c == '>' || c == '(' || c == ')';
        }

        private static int extractRef(String dict, String key) {
            int v = findTopKeyValueStart(dict, key);
            if (v < 0) return -1;
            int e = readIntEnd(dict, v);
            if (e <= v) return -1;
            return Integer.parseInt(dict.substring(v, e));
        }

        private static int extractInt(String dict, String key, int def) {
            Matcher m = Pattern.compile(Pattern.quote(key) + "\\s+([+-]?\\d+)").matcher(dict);
            if (m.find()) return Integer.parseInt(m.group(1));
            return def;
        }

        private static int extractTopInt(String dict, String key, int def) {
            int v = findTopKeyValueStart(dict, key);
            if (v < 0) return def;
            int e = readIntEnd(dict, v);
            if (e <= v) return def;
            return Integer.parseInt(dict.substring(v, e));
        }

        private static int[] extractIntArray(String dict, String key) {
            int v = findTopKeyValueStart(dict, key);
            if (v < 0 || v >= dict.length() || dict.charAt(v) != '[') return null;
            int close = dict.indexOf(']', v);
            if (close < 0) return null;
            String inside = dict.substring(v + 1, close).trim();
            if (inside.isEmpty()) return new int[0];
            String[] parts = inside.split("\\s+");
            int[] out = new int[parts.length];
            for (int i = 0; i < parts.length; i++) out[i] = Integer.parseInt(parts[i]);
            return out;
        }

        private static List<Integer> extractKids(String dict) {
            List<Integer> out = new ArrayList<>();
            int v = findTopKeyValueStart(dict, "/Kids");
            if (v < 0 || v >= dict.length() || dict.charAt(v) != '[') return out;
            int close = dict.indexOf(']', v);
            if (close < 0) return out;
            Matcher m = Pattern.compile("(\\d+)\\s+\\d+\\s+R").matcher(dict.substring(v + 1, close));
            while (m.find()) out.add(Integer.parseInt(m.group(1)));
            return out;
        }

        private static String setTopRotate(String dict, int newRot) {
            int valStart = findTopKeyValueStart(dict, "/Rotate");
            if (valStart >= 0) {
                int valEnd = readIntEnd(dict, valStart);
                if (valEnd > valStart) {
                    return dict.substring(0, valStart) + newRot + dict.substring(valEnd);
                }
            }
            int open = dict.indexOf("<<");
            if (open >= 0) {
                return dict.substring(0, open + 2) + "/Rotate " + newRot + " " + dict.substring(open + 2);
            }
            return dict;
        }

        private static final class ScannerTok {
            final String s;
            int i;

            ScannerTok(String s) {
                this.s = s;
            }

            int nextInt() {
                i = skipWs(s, i);
                int e = readIntEnd(s, i);
                int v = Integer.parseInt(s.substring(i, e));
                i = e;
                return v;
            }
        }
    }
}
