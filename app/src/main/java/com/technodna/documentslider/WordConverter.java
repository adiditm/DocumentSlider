package com.technodna.documentslider;

import android.content.Context;
import android.net.Uri;
import android.util.Base64;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Converts Word documents to simple HTML for display in a WebView.
 * .docx : paragraphs, headings, bold/italic/underline/colour/size, lists (bullets), tables, embedded images.
 * .doc  : plain text of the main document body (binary format, no formatting).
 */
public final class WordConverter {
    private static final int MAX_BYTES = 80 * 1024 * 1024;

    private WordConverter() {
    }

    public static String toHtml(Context c, MediaItem item) {
        try {
            byte[] data = readAll(c.getContentResolver().openInputStream(Uri.parse(item.uri)));
            String body;
            if (data.length > 4 && data[0] == 'P' && data[1] == 'K') {
                body = docxBody(c, data); // zip container => .docx (whatever the extension says)
            } else if (data.length > 8 && (data[0] & 0xFF) == 0xD0 && (data[1] & 0xFF) == 0xCF) {
                body = docBody(c, data);
            } else {
                return page("<p>" + Lang.t(c, "Unrecognized document format.", "Format dokumen tidak dikenali.") + "</p>");
            }
            return page(body);
        } catch (Throwable t) {
            return page("<p>" + Lang.t(c, "Cannot open this document.", "Tidak dapat membuka dokumen ini.")
                    + "<br><small>" + esc(String.valueOf(t.getMessage())) + "</small></p>");
        }
    }

    private static String page(String body) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
                + "<style>body{font-family:sans-serif;font-size:16px;line-height:1.45;color:#111;background:#fff;"
                + "margin:0;padding:18px 22px;word-wrap:break-word;overflow-wrap:break-word}"
                + "img{max-width:100%;height:auto}p{margin:0 0 .7em 0;min-height:1em}"
                + "h1,h2,h3,h4,h5,h6{margin:.9em 0 .4em 0;line-height:1.25}"
                + "table{border-collapse:collapse;margin:.5em 0;max-width:100%}"
                + "td{border:1px solid #888;padding:4px 7px;vertical-align:top}hr{border:0;border-top:2px dashed #bbb;margin:1.4em 0}"
                + "</style></head><body>" + body + "</body></html>";
    }

    // ------------------------------------------------------------------ .docx

    private static String docxBody(Context c, byte[] zipBytes) throws Exception {
        byte[] docXml = null, relsXml = null;
        Map<String, byte[]> media = new HashMap<>();
        ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zipBytes));
        ZipEntry e;
        long mediaTotal = 0;
        while ((e = zin.getNextEntry()) != null) {
            String n = e.getName();
            if (n.equals("word/document.xml")) {
                docXml = readAll(zin, false);
            } else if (n.equals("word/_rels/document.xml.rels")) {
                relsXml = readAll(zin, false);
            } else if (n.startsWith("word/media/") && mediaTotal < 60L * 1024 * 1024) {
                byte[] b = readAll(zin, false);
                mediaTotal += b.length;
                media.put(n, b);
            }
        }
        if (docXml == null) throw new IOException(Lang.t(c, "Missing word/document.xml", "word/document.xml tidak ada"));
        Map<String, String> rels = new HashMap<>();
        if (relsXml != null) {
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(relsXml), "UTF-8");
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev == XmlPullParser.START_TAG && p.getName().endsWith("Relationship")) {
                    String id = p.getAttributeValue(null, "Id"), t = p.getAttributeValue(null, "Target");
                    if (id != null && t != null) rels.put(id, t);
                }
            }
        }
        return new DocxParser(rels, media).parse(docXml);
    }

    private static final class DocxParser {
        final Map<String, String> rels;
        final Map<String, byte[]> media;
        final Deque<StringBuilder> bufs = new ArrayDeque<>();
        StringBuilder para;
        String pStyle, jc;
        boolean isList, inPPr, inRun, inRPr;
        boolean bold, italic, underline, strike;
        String color;
        int sizeHalfPt;

        DocxParser(Map<String, String> rels, Map<String, byte[]> media) {
            this.rels = rels;
            this.media = media;
        }

        String parse(byte[] xml) throws Exception {
            XmlPullParser p = Xml.newPullParser();
            // keep "w:p"-style qualified names (some Android versions default to namespace processing)
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            bufs.push(new StringBuilder());
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev == XmlPullParser.START_TAG) start(p);
                else if (ev == XmlPullParser.END_TAG) end(p.getName());
            }
            while (bufs.size() > 1) {
                StringBuilder s = bufs.pop();
                bufs.peek().append(s);
            }
            return bufs.peek().toString();
        }

        private boolean on(XmlPullParser p) {
            String v = p.getAttributeValue(null, "w:val");
            return v == null || !(v.equals("0") || v.equals("false") || v.equals("none"));
        }

        private void start(XmlPullParser p) throws Exception {
            String n = p.getName();
            switch (n) {
                case "mc:Fallback": { // duplicate of an mc:Choice; skip whole subtree
                    int depth = 1;
                    while (depth > 0) {
                        int ev = p.next();
                        if (ev == XmlPullParser.START_TAG) depth++;
                        else if (ev == XmlPullParser.END_TAG) depth--;
                        else if (ev == XmlPullParser.END_DOCUMENT) return;
                    }
                    return;
                }
                case "w:tbl":
                    bufs.push(new StringBuilder("<table>"));
                    break;
                case "w:tr":
                    bufs.peek().append("<tr>");
                    break;
                case "w:tc":
                    bufs.push(new StringBuilder());
                    break;
                case "w:p":
                    para = new StringBuilder();
                    pStyle = null;
                    jc = null;
                    isList = false;
                    break;
                case "w:pPr":
                    inPPr = true;
                    break;
                case "w:pStyle":
                    pStyle = p.getAttributeValue(null, "w:val");
                    break;
                case "w:jc":
                    jc = p.getAttributeValue(null, "w:val");
                    break;
                case "w:numPr":
                    if (inPPr) isList = true;
                    break;
                case "w:r":
                    inRun = true;
                    bold = italic = underline = strike = false;
                    color = null;
                    sizeHalfPt = 0;
                    break;
                case "w:rPr":
                    inRPr = inRun;
                    break;
                case "w:b":
                    if (inRPr) bold = on(p);
                    break;
                case "w:i":
                    if (inRPr) italic = on(p);
                    break;
                case "w:u":
                    if (inRPr) underline = on(p);
                    break;
                case "w:strike":
                    if (inRPr) strike = on(p);
                    break;
                case "w:color":
                    if (inRPr) color = p.getAttributeValue(null, "w:val");
                    break;
                case "w:sz":
                    if (inRPr) {
                        try {
                            sizeHalfPt = Integer.parseInt(p.getAttributeValue(null, "w:val"));
                        } catch (Exception ignored) {
                        }
                    }
                    break;
                case "w:t":
                    if (para != null) {
                        String text = p.nextText();
                        run(esc(text));
                    }
                    break;
                case "w:tab":
                    if (inRun && para != null) para.append("&emsp;");
                    break;
                case "w:br":
                case "w:cr":
                    if (para != null) {
                        String type = p.getAttributeValue(null, "w:type");
                        para.append("page".equals(type) ? "<hr>" : "<br>");
                    }
                    break;
                case "a:blip": {
                    String id = p.getAttributeValue(null, "r:embed");
                    if (id != null) image(id);
                    break;
                }
                case "v:imagedata": {
                    String id = p.getAttributeValue(null, "r:id");
                    if (id != null) image(id);
                    break;
                }
                default:
                    break;
            }
        }

        private void end(String n) {
            switch (n) {
                case "w:pPr":
                    inPPr = false;
                    break;
                case "w:rPr":
                    inRPr = false;
                    break;
                case "w:r":
                    inRun = false;
                    break;
                case "w:p":
                    endParagraph();
                    break;
                case "w:tc": {
                    StringBuilder cell = bufs.pop();
                    bufs.peek().append("<td>").append(cell).append("</td>");
                    break;
                }
                case "w:tr":
                    bufs.peek().append("</tr>");
                    break;
                case "w:tbl": {
                    StringBuilder t = bufs.pop();
                    t.append("</table>");
                    bufs.peek().append(t);
                    break;
                }
                default:
                    break;
            }
        }

        private void run(String html) {
            StringBuilder style = new StringBuilder();
            if (color != null && color.matches("[0-9A-Fa-f]{6}")) style.append("color:#").append(color).append(';');
            if (sizeHalfPt > 0) style.append("font-size:").append(sizeHalfPt / 2f).append("pt;");
            String h = html;
            if (bold) h = "<b>" + h + "</b>";
            if (italic) h = "<i>" + h + "</i>";
            if (underline) h = "<u>" + h + "</u>";
            if (strike) h = "<s>" + h + "</s>";
            if (style.length() > 0) h = "<span style=\"" + style + "\">" + h + "</span>";
            para.append(h);
        }

        private void image(String rid) {
            String target = rels.get(rid);
            if (target == null || para == null) return;
            String path = target.startsWith("/") ? target.substring(1) : "word/" + target;
            byte[] b = media.get(path);
            if (b == null) return;
            String lower = path.toLowerCase(Locale.ROOT);
            String mime = lower.endsWith(".png") ? "image/png" : lower.endsWith(".gif") ? "image/gif"
                    : lower.endsWith(".jpg") || lower.endsWith(".jpeg") ? "image/jpeg"
                    : lower.endsWith(".bmp") ? "image/bmp" : null;
            if (mime == null) return; // emf/wmf etc. are not displayable
            para.append("<img src=\"data:").append(mime).append(";base64,")
                    .append(Base64.encodeToString(b, Base64.NO_WRAP)).append("\">");
        }

        private void endParagraph() {
            if (para == null) return;
            String tag = "p";
            if (pStyle != null) {
                String s = pStyle.toLowerCase(Locale.ROOT);
                if (s.equals("title")) tag = "h1";
                else if (s.startsWith("heading") && s.length() > 7 && Character.isDigit(s.charAt(7))) {
                    tag = "h" + Math.max(1, Math.min(6, s.charAt(7) - '0'));
                }
            }
            String attr = "";
            if ("center".equals(jc)) attr = " style=\"text-align:center\"";
            else if ("right".equals(jc) || "end".equals(jc)) attr = " style=\"text-align:right\"";
            else if ("both".equals(jc)) attr = " style=\"text-align:justify\"";
            String content = para.length() == 0 ? "&nbsp;" : para.toString();
            if (isList) content = "&bull;&nbsp;" + content;
            bufs.peek().append('<').append(tag).append(attr).append('>').append(content)
                    .append("</").append(tag).append('>');
            para = null;
        }
    }

    // ------------------------------------------------------------------ .doc (OLE2 / Word 97-2003)

    private static String docBody(Context c, byte[] file) throws IOException {
        Ole ole = new Ole(c, file);
        byte[] wd = ole.stream("WordDocument");
        if (wd == null) throw new IOException(Lang.t(c, "Not a Word document", "Bukan dokumen Word"));
        int flags = u16(wd, 0x0A);
        if ((flags & 0x0100) != 0) throw new IOException(Lang.t(c, "Document is password-protected", "Dokumen dikunci kata sandi"));
        byte[] table = ole.stream((flags & 0x0200) != 0 ? "1Table" : "0Table");
        if (table == null) throw new IOException(Lang.t(c, "Document table not found", "Tabel dokumen tidak ditemukan"));

        int csw = u16(wd, 32);
        int pos = 32 + 2 + csw * 2;
        int cslw = u16(wd, pos);
        int lwPos = pos + 2;
        int ccpText = (int) u32(wd, lwPos + 3 * 4);
        int blob = lwPos + cslw * 4 + 2;
        int fcClx = (int) u32(wd, blob + 33 * 8);
        int lcbClx = (int) u32(wd, blob + 33 * 8 + 4);
        if (lcbClx <= 0 || fcClx < 0 || fcClx + lcbClx > table.length)
            throw new IOException(Lang.t(c, "Unrecognized document structure", "Struktur dokumen tidak dikenali"));

        int p = fcClx;
        int end = fcClx + lcbClx;
        while (p < end && (table[p] & 0xFF) == 1) p += 3 + u16(table, p + 1);
        if (p >= end || (table[p] & 0xFF) != 2)
            throw new IOException(Lang.t(c, "Document text not found", "Teks dokumen tidak ditemukan"));
        int lcb = (int) u32(table, p + 1);
        int plc = p + 5;
        int n = (lcb - 4) / 12;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < n && text.length() < ccpText; i++) {
            long cpStart = u32(table, plc + i * 4);
            long cpEnd = u32(table, plc + (i + 1) * 4);
            long fc = u32(table, plc + (n + 1) * 4 + i * 8 + 2);
            int chars = (int) Math.min(cpEnd - cpStart, ccpText - cpStart);
            if (chars <= 0) continue;
            boolean compressed = (fc & 0x40000000L) != 0;
            if (compressed) {
                int off = (int) ((fc & 0x3FFFFFFFL) / 2);
                if (off + chars > wd.length) chars = Math.max(0, wd.length - off);
                text.append(new String(wd, off, chars, "windows-1252"));
            } else {
                int off = (int) fc;
                if (off + chars * 2 > wd.length) chars = Math.max(0, (wd.length - off) / 2);
                text.append(new String(wd, off, chars * 2, "UTF-16LE"));
            }
        }
        return textToHtml(text);
    }

    private static String textToHtml(CharSequence t) {
        StringBuilder out = new StringBuilder();
        StringBuilder line = new StringBuilder();
        Deque<Boolean> skip = new ArrayDeque<>(); // inside a field: true while reading the field code
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            boolean skipping = !skip.isEmpty() && skip.peek();
            if (ch == 0x13) {
                skip.push(true);
            } else if (ch == 0x14) {
                if (!skip.isEmpty()) {
                    skip.pop();
                    skip.push(false);
                }
            } else if (ch == 0x15) {
                if (!skip.isEmpty()) skip.pop();
            } else if (skipping) {
                // field instruction text, not shown
            } else if (ch == '\r') {
                out.append("<p>").append(line.length() == 0 ? "&nbsp;" : line).append("</p>");
                line.setLength(0);
            } else if (ch == 0x07) {
                line.append("&emsp;");
            } else if (ch == 0x0B) {
                line.append("<br>");
            } else if (ch == 0x0C) {
                line.append("<hr>");
            } else if (ch == '\t') {
                line.append("&emsp;");
            } else if (ch >= 0x20) {
                line.append(esc(String.valueOf(ch)));
            }
        }
        if (line.length() > 0) out.append("<p>").append(line).append("</p>");
        return out.toString();
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8) | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
    }

    /** Minimal OLE2 compound-file reader (enough to pull out named streams). */
    private static final class Ole {
        final byte[] d;
        final int sectorSize, miniSize, miniCutoff;
        final int[] fat;
        int[] miniFat = new int[0];
        byte[] miniStream = new byte[0];
        final Map<String, int[]> entries = new HashMap<>(); // name -> {start, size}

        Ole(Context c, byte[] data) throws IOException {
            d = data;
            if (d.length < 512) throw new IOException(Lang.t(c, "File too small", "File terlalu kecil"));
            sectorSize = 1 << u16(d, 0x1E);
            miniSize = 1 << u16(d, 0x20);
            miniCutoff = (int) u32(d, 0x38);
            int nFat = (int) u32(d, 0x2C);
            int dirStart = (int) u32(d, 0x30);
            int miniFatStart = (int) u32(d, 0x3C);
            int difatStart = (int) u32(d, 0x44);
            int nDifat = (int) u32(d, 0x48);

            int[] fatSectors = new int[nFat];
            int idx = 0;
            for (int i = 0; i < 109 && idx < nFat; i++) fatSectors[idx++] = (int) u32(d, 0x4C + i * 4);
            int ds = difatStart;
            for (int k = 0; k < nDifat && idx < nFat && ds >= 0; k++) {
                int base = sectorOffset(ds);
                int per = sectorSize / 4 - 1;
                for (int i = 0; i < per && idx < nFat; i++) fatSectors[idx++] = (int) u32(d, base + i * 4);
                ds = (int) u32(d, base + per * 4);
            }
            int per = sectorSize / 4;
            fat = new int[nFat * per];
            for (int i = 0; i < nFat; i++) {
                int base = sectorOffset(fatSectors[i]);
                for (int j = 0; j < per; j++) fat[i * per + j] = (int) u32(d, base + j * 4);
            }

            byte[] dir = chain(dirStart, -1);
            int rootStart = -1, rootSize = 0;
            for (int o = 0; o + 128 <= dir.length; o += 128) {
                int nameLen = u16(dir, o + 0x40);
                int type = dir[o + 0x42] & 0xFF;
                if (type == 0 || nameLen < 2) continue;
                String name = new String(dir, o, nameLen - 2, "UTF-16LE");
                int start = (int) u32(dir, o + 0x74);
                int size = (int) u32(dir, o + 0x78);
                if (type == 5) {
                    rootStart = start;
                    rootSize = size;
                } else if (type == 2 && !entries.containsKey(name)) {
                    entries.put(name, new int[]{start, size});
                }
            }
            if (rootStart >= 0) miniStream = chain(rootStart, rootSize);
            if (miniFatStart >= 0) {
                byte[] mf = chain(miniFatStart, -1);
                miniFat = new int[mf.length / 4];
                for (int i = 0; i < miniFat.length; i++) miniFat[i] = (int) u32(mf, i * 4);
            }
        }

        int sectorOffset(int s) throws IOException {
            long off = (long) (s + 1) * sectorSize;
            if (s < 0 || off + sectorSize > d.length) throw new IOException("Sector out of range");
            return (int) off;
        }

        byte[] chain(int start, int size) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int s = start, guard = 0;
            while (s >= 0 && s < fat.length + 0 && guard++ < fat.length + 1) {
                int off = sectorOffset(s);
                out.write(d, off, sectorSize);
                s = fat[s];
                if (s == -2) break; // ENDOFCHAIN (0xFFFFFFFE)
            }
            byte[] b = out.toByteArray();
            if (size >= 0 && size < b.length) {
                byte[] t = new byte[size];
                System.arraycopy(b, 0, t, 0, size);
                return t;
            }
            return b;
        }

        byte[] stream(String name) throws IOException {
            int[] e = entries.get(name);
            if (e == null) return null;
            int start = e[0], size = e[1];
            if (size >= miniCutoff) return chain(start, size);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int s = start, guard = 0;
            while (s >= 0 && s < miniFat.length && guard++ < miniFat.length + 1) {
                int off = s * miniSize;
                if (off + miniSize > miniStream.length) break;
                out.write(miniStream, off, miniSize);
                s = miniFat[s];
                if (s == -2) break;
            }
            byte[] b = out.toByteArray();
            if (size < b.length) {
                byte[] t = new byte[size];
                System.arraycopy(b, 0, t, 0, size);
                return t;
            }
            return b;
        }
    }

    // ------------------------------------------------------------------ helpers

    private static byte[] readAll(InputStream in) throws IOException {
        if (in == null) throw new IOException("Cannot open file");
        try {
            return readAll(in, true);
        } finally {
            in.close();
        }
    }

    private static byte[] readAll(InputStream in, boolean limit) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (limit && bo.size() > MAX_BYTES) throw new IOException("File too large");
        }
        return bo.toByteArray();
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    b.append("&amp;");
                    break;
                case '<':
                    b.append("&lt;");
                    break;
                case '>':
                    b.append("&gt;");
                    break;
                case '"':
                    b.append("&quot;");
                    break;
                default:
                    b.append(c);
            }
        }
        return b.toString();
    }
}
