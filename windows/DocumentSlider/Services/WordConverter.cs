using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Text;
using System.Text.RegularExpressions;
using System.Xml;

namespace DocumentSlider
{
    /// <summary>
    /// Converts Word documents to simple HTML (shown in WebView2).
    /// .docx : paragraphs, headings, bold/italic/underline/colour/size, bullet lists, tables, embedded images.
    /// .doc  : plain text of the main document body (binary format, no formatting).
    /// </summary>
    public static class WordConverter
    {
        const long MaxBytes = 120L * 1024 * 1024;

        static WordConverter()
        {
            Encoding.RegisterProvider(CodePagesEncodingProvider.Instance);
        }

        public static string ToHtml(string path)
        {
            try
            {
                if (new FileInfo(path).Length > MaxBytes) throw new IOException("File terlalu besar");
                byte[] data = File.ReadAllBytes(path);
                string body;
                if (data.Length > 4 && data[0] == 'P' && data[1] == 'K') body = DocxBody(data);   // zip => .docx whatever the extension
                else if (data.Length > 8 && data[0] == 0xD0 && data[1] == 0xCF) body = DocBody(data);
                else return Page("<p>Format dokumen tidak dikenali.</p>");
                return Page(body);
            }
            catch (Exception ex)
            {
                return Page("<p>Tidak dapat membuka dokumen ini.<br><small>" + Esc(ex.Message) + "</small></p>");
            }
        }

        static string Page(string body)
        {
            return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<style>html{background:#e9ecef}body{font-family:'Segoe UI',sans-serif;font-size:16px;line-height:1.5;color:#111;"
                + "background:#fff;margin:0 auto;padding:32px 48px;max-width:860px;min-height:100vh;box-sizing:border-box;"
                + "word-wrap:break-word;overflow-wrap:break-word;box-shadow:0 0 12px rgba(0,0,0,.15)}"
                + "img{max-width:100%;height:auto}p{margin:0 0 .7em 0;min-height:1em}"
                + "h1,h2,h3,h4,h5,h6{margin:.9em 0 .4em 0;line-height:1.25}"
                + "table{border-collapse:collapse;margin:.5em 0;max-width:100%}"
                + "td{border:1px solid #888;padding:4px 7px;vertical-align:top}hr{border:0;border-top:2px dashed #bbb;margin:1.4em 0}"
                + "</style></head><body>" + body + "</body></html>";
        }

        // ------------------------------------------------------------------ .docx

        static string DocxBody(byte[] zipBytes)
        {
            byte[] docXml = null, relsXml = null;
            var media = new Dictionary<string, byte[]>();
            long mediaTotal = 0;
            using (var zip = new ZipArchive(new MemoryStream(zipBytes), ZipArchiveMode.Read))
            {
                foreach (var e in zip.Entries)
                {
                    string n = e.FullName;
                    if (n == "word/document.xml") docXml = ReadEntry(e);
                    else if (n == "word/_rels/document.xml.rels") relsXml = ReadEntry(e);
                    else if (n.StartsWith("word/media/", StringComparison.Ordinal) && mediaTotal < 80L * 1024 * 1024)
                    {
                        byte[] b = ReadEntry(e);
                        mediaTotal += b.Length;
                        media[n] = b;
                    }
                }
            }
            if (docXml == null) throw new IOException("word/document.xml tidak ada");

            var rels = new Dictionary<string, string>();
            if (relsXml != null)
            {
                using (var r = XmlReader.Create(new MemoryStream(relsXml), XmlSettings()))
                {
                    while (r.Read())
                    {
                        if (r.NodeType == XmlNodeType.Element && r.Name.EndsWith("Relationship", StringComparison.Ordinal))
                        {
                            string id = r.GetAttribute("Id"), t = r.GetAttribute("Target");
                            if (id != null && t != null) rels[id] = t;
                        }
                    }
                }
            }
            return new DocxParser(rels, media).Parse(docXml);
        }

        static XmlReaderSettings XmlSettings()
        {
            return new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null };
        }

        static byte[] ReadEntry(ZipArchiveEntry e)
        {
            using (var s = e.Open())
            using (var ms = new MemoryStream())
            {
                s.CopyTo(ms);
                return ms.ToArray();
            }
        }

        sealed class DocxParser
        {
            readonly Dictionary<string, string> rels;
            readonly Dictionary<string, byte[]> media;
            readonly Stack<StringBuilder> bufs = new Stack<StringBuilder>();
            StringBuilder para;
            string pStyle, jc, color;
            bool isList, inPPr, inRun, inRPr, bold, italic, underline, strike;
            int sizeHalfPt;

            public DocxParser(Dictionary<string, string> rels, Dictionary<string, byte[]> media)
            {
                this.rels = rels;
                this.media = media;
            }

            public string Parse(byte[] xml)
            {
                bufs.Push(new StringBuilder());
                using (var r = XmlReader.Create(new MemoryStream(xml), XmlSettings()))
                {
                    bool again = false;
                    while (again || r.Read())
                    {
                        again = false;
                        if (r.NodeType == XmlNodeType.Element)
                        {
                            bool empty = r.IsEmptyElement;
                            string n = r.Name;
                            if (n == "mc:Fallback")
                            {
                                r.Skip(); // duplicate of an mc:Choice
                                again = true;
                                continue;
                            }
                            if (n == "w:t")
                            {
                                if (empty) continue;
                                string text = r.ReadElementContentAsString();
                                if (para != null) Run(Esc(text));
                                again = true;
                                continue;
                            }
                            Start(n, r);
                            if (empty) End(n);
                        }
                        else if (r.NodeType == XmlNodeType.EndElement)
                        {
                            End(r.Name);
                        }
                    }
                }
                while (bufs.Count > 1)
                {
                    var s = bufs.Pop();
                    bufs.Peek().Append(s);
                }
                return bufs.Peek().ToString();
            }

            static bool On(XmlReader r)
            {
                string v = r.GetAttribute("w:val");
                return v == null || !(v == "0" || v == "false" || v == "none");
            }

            void Start(string n, XmlReader r)
            {
                switch (n)
                {
                    case "w:tbl": bufs.Push(new StringBuilder("<table>")); break;
                    case "w:tr": bufs.Peek().Append("<tr>"); break;
                    case "w:tc": bufs.Push(new StringBuilder()); break;
                    case "w:p":
                        para = new StringBuilder();
                        pStyle = null; jc = null; isList = false;
                        break;
                    case "w:pPr": inPPr = true; break;
                    case "w:pStyle": pStyle = r.GetAttribute("w:val"); break;
                    case "w:jc": jc = r.GetAttribute("w:val"); break;
                    case "w:numPr": if (inPPr) isList = true; break;
                    case "w:r":
                        inRun = true;
                        bold = italic = underline = strike = false;
                        color = null;
                        sizeHalfPt = 0;
                        break;
                    case "w:rPr": inRPr = inRun; break;
                    case "w:b": if (inRPr) bold = On(r); break;
                    case "w:i": if (inRPr) italic = On(r); break;
                    case "w:u": if (inRPr) underline = On(r); break;
                    case "w:strike": if (inRPr) strike = On(r); break;
                    case "w:color": if (inRPr) color = r.GetAttribute("w:val"); break;
                    case "w:sz":
                        if (inRPr) int.TryParse(r.GetAttribute("w:val"), NumberStyles.Integer, CultureInfo.InvariantCulture, out sizeHalfPt);
                        break;
                    case "w:tab": if (inRun && para != null) para.Append("&emsp;"); break;
                    case "w:br":
                    case "w:cr":
                        if (para != null) para.Append(r.GetAttribute("w:type") == "page" ? "<hr>" : "<br>");
                        break;
                    case "a:blip":
                        {
                            string id = r.GetAttribute("r:embed");
                            if (id != null) Image(id);
                            break;
                        }
                    case "v:imagedata":
                        {
                            string id = r.GetAttribute("r:id");
                            if (id != null) Image(id);
                            break;
                        }
                }
            }

            void End(string n)
            {
                switch (n)
                {
                    case "w:pPr": inPPr = false; break;
                    case "w:rPr": inRPr = false; break;
                    case "w:r": inRun = false; break;
                    case "w:p": EndParagraph(); break;
                    case "w:tc":
                        {
                            var cell = bufs.Pop();
                            bufs.Peek().Append("<td>").Append(cell).Append("</td>");
                            break;
                        }
                    case "w:tr": bufs.Peek().Append("</tr>"); break;
                    case "w:tbl":
                        {
                            var t = bufs.Pop();
                            t.Append("</table>");
                            bufs.Peek().Append(t);
                            break;
                        }
                }
            }

            void Run(string html)
            {
                var style = new StringBuilder();
                if (color != null && Regex.IsMatch(color, "^[0-9A-Fa-f]{6}$")) style.Append("color:#").Append(color).Append(';');
                if (sizeHalfPt > 0) style.Append("font-size:").Append((sizeHalfPt / 2.0).ToString(CultureInfo.InvariantCulture)).Append("pt;");
                string h = html;
                if (bold) h = "<b>" + h + "</b>";
                if (italic) h = "<i>" + h + "</i>";
                if (underline) h = "<u>" + h + "</u>";
                if (strike) h = "<s>" + h + "</s>";
                if (style.Length > 0) h = "<span style=\"" + style + "\">" + h + "</span>";
                para.Append(h);
            }

            void Image(string rid)
            {
                if (!rels.TryGetValue(rid, out string target) || para == null) return;
                string path = target.StartsWith("/") ? target.Substring(1) : "word/" + target;
                if (!media.TryGetValue(path, out byte[] b)) return;
                string lower = path.ToLowerInvariant();
                string mime = lower.EndsWith(".png") ? "image/png" : lower.EndsWith(".gif") ? "image/gif"
                    : lower.EndsWith(".jpg") || lower.EndsWith(".jpeg") ? "image/jpeg"
                    : lower.EndsWith(".bmp") ? "image/bmp" : null;
                if (mime == null) return; // emf/wmf are not displayable
                para.Append("<img src=\"data:").Append(mime).Append(";base64,").Append(Convert.ToBase64String(b)).Append("\">");
            }

            void EndParagraph()
            {
                if (para == null) return;
                string tag = "p";
                if (pStyle != null)
                {
                    string s = pStyle.ToLowerInvariant();
                    if (s == "title") tag = "h1";
                    else if (s.StartsWith("heading") && s.Length > 7 && char.IsDigit(s[7]))
                        tag = "h" + Math.Max(1, Math.Min(6, s[7] - '0'));
                }
                string attr = "";
                if (jc == "center") attr = " style=\"text-align:center\"";
                else if (jc == "right" || jc == "end") attr = " style=\"text-align:right\"";
                else if (jc == "both") attr = " style=\"text-align:justify\"";
                string content = para.Length == 0 ? "&nbsp;" : para.ToString();
                if (isList) content = "&bull;&nbsp;" + content;
                bufs.Peek().Append('<').Append(tag).Append(attr).Append('>').Append(content).Append("</").Append(tag).Append('>');
                para = null;
            }
        }

        // ------------------------------------------------------------------ .doc (OLE2 / Word 97-2003)

        static string DocBody(byte[] file)
        {
            var ole = new Ole(file);
            byte[] wd = ole.Stream("WordDocument");
            if (wd == null) throw new IOException("Bukan dokumen Word");
            int flags = U16(wd, 0x0A);
            if ((flags & 0x0100) != 0) throw new IOException("Dokumen dikunci kata sandi");
            byte[] table = ole.Stream((flags & 0x0200) != 0 ? "1Table" : "0Table");
            if (table == null) throw new IOException("Tabel dokumen tidak ditemukan");

            int csw = U16(wd, 32);
            int pos = 32 + 2 + csw * 2;
            int cslw = U16(wd, pos);
            int lwPos = pos + 2;
            int ccpText = (int)U32(wd, lwPos + 3 * 4);
            int blob = lwPos + cslw * 4 + 2;
            int fcClx = (int)U32(wd, blob + 33 * 8);
            int lcbClx = (int)U32(wd, blob + 33 * 8 + 4);
            if (lcbClx <= 0 || fcClx < 0 || fcClx + lcbClx > table.Length) throw new IOException("Struktur dokumen tidak dikenali");

            int p = fcClx, end = fcClx + lcbClx;
            while (p < end && table[p] == 1) p += 3 + U16(table, p + 1);
            if (p >= end || table[p] != 2) throw new IOException("Teks dokumen tidak ditemukan");
            int lcb = (int)U32(table, p + 1);
            int plc = p + 5;
            int n = (lcb - 4) / 12;
            var text = new StringBuilder();
            var cp1252 = Encoding.GetEncoding(1252);
            for (int i = 0; i < n && text.Length < ccpText; i++)
            {
                long cpStart = U32(table, plc + i * 4);
                long cpEnd = U32(table, plc + (i + 1) * 4);
                long fc = U32(table, plc + (n + 1) * 4 + i * 8 + 2);
                int chars = (int)Math.Min(cpEnd - cpStart, ccpText - cpStart);
                if (chars <= 0) continue;
                if ((fc & 0x40000000L) != 0)
                {
                    int off = (int)((fc & 0x3FFFFFFFL) / 2);
                    if (off + chars > wd.Length) chars = Math.Max(0, wd.Length - off);
                    text.Append(cp1252.GetString(wd, off, chars));
                }
                else
                {
                    int off = (int)fc;
                    if (off + chars * 2 > wd.Length) chars = Math.Max(0, (wd.Length - off) / 2);
                    text.Append(Encoding.Unicode.GetString(wd, off, chars * 2));
                }
            }
            return TextToHtml(text.ToString());
        }

        static string TextToHtml(string t)
        {
            var o = new StringBuilder();
            var line = new StringBuilder();
            var skip = new Stack<bool>(); // inside a field: true while reading the field code
            foreach (char ch in t)
            {
                bool skipping = skip.Count > 0 && skip.Peek();
                if (ch == 0x13) skip.Push(true);
                else if (ch == 0x14) { if (skip.Count > 0) { skip.Pop(); skip.Push(false); } }
                else if (ch == 0x15) { if (skip.Count > 0) skip.Pop(); }
                else if (skipping) { /* field instruction text, not shown */ }
                else if (ch == '\r') { o.Append("<p>").Append(line.Length == 0 ? "&nbsp;" : line.ToString()).Append("</p>"); line.Clear(); }
                else if (ch == 0x07) line.Append("&emsp;");
                else if (ch == 0x0B) line.Append("<br>");
                else if (ch == 0x0C) line.Append("<hr>");
                else if (ch == '\t') line.Append("&emsp;");
                else if (ch >= 0x20) line.Append(Esc(ch.ToString()));
            }
            if (line.Length > 0) o.Append("<p>").Append(line).Append("</p>");
            return o.ToString();
        }

        static int U16(byte[] b, int o) => b[o] | (b[o + 1] << 8);

        static long U32(byte[] b, int o) => b[o] | ((long)b[o + 1] << 8) | ((long)b[o + 2] << 16) | ((long)b[o + 3] << 24);

        /// <summary>Minimal OLE2 compound-file reader (enough to pull out named streams).</summary>
        sealed class Ole
        {
            readonly byte[] d;
            readonly int sectorSize, miniSize, miniCutoff;
            readonly int[] fat;
            int[] miniFat = new int[0];
            byte[] miniStream = new byte[0];
            readonly Dictionary<string, int[]> entries = new Dictionary<string, int[]>(); // name -> {start, size}

            public Ole(byte[] data)
            {
                d = data;
                if (d.Length < 512) throw new IOException("File terlalu kecil");
                sectorSize = 1 << U16(d, 0x1E);
                miniSize = 1 << U16(d, 0x20);
                miniCutoff = (int)U32(d, 0x38);
                int nFat = (int)U32(d, 0x2C);
                int dirStart = unchecked((int)U32(d, 0x30));
                int miniFatStart = unchecked((int)U32(d, 0x3C));
                int difatStart = unchecked((int)U32(d, 0x44));
                int nDifat = (int)U32(d, 0x48);

                var fatSectors = new int[nFat];
                int idx = 0;
                for (int i = 0; i < 109 && idx < nFat; i++) fatSectors[idx++] = unchecked((int)U32(d, 0x4C + i * 4));
                int ds = difatStart;
                for (int k = 0; k < nDifat && idx < nFat && ds >= 0; k++)
                {
                    int bse = SectorOffset(ds);
                    int per0 = sectorSize / 4 - 1;
                    for (int i = 0; i < per0 && idx < nFat; i++) fatSectors[idx++] = unchecked((int)U32(d, bse + i * 4));
                    ds = unchecked((int)U32(d, bse + per0 * 4));
                }
                int per = sectorSize / 4;
                fat = new int[nFat * per];
                for (int i = 0; i < nFat; i++)
                {
                    int bse = SectorOffset(fatSectors[i]);
                    for (int j = 0; j < per; j++) fat[i * per + j] = unchecked((int)U32(d, bse + j * 4));
                }

                byte[] dir = Chain(dirStart, -1);
                int rootStart = -1, rootSize = 0;
                for (int o = 0; o + 128 <= dir.Length; o += 128)
                {
                    int nameLen = U16(dir, o + 0x40);
                    int type = dir[o + 0x42];
                    if (type == 0 || nameLen < 2) continue;
                    string name = Encoding.Unicode.GetString(dir, o, nameLen - 2);
                    int start = unchecked((int)U32(dir, o + 0x74));
                    int size = unchecked((int)U32(dir, o + 0x78));
                    if (type == 5) { rootStart = start; rootSize = size; }
                    else if (type == 2 && !entries.ContainsKey(name)) entries[name] = new[] { start, size };
                }
                if (rootStart >= 0) miniStream = Chain(rootStart, rootSize);
                if (miniFatStart >= 0)
                {
                    byte[] mf = Chain(miniFatStart, -1);
                    miniFat = new int[mf.Length / 4];
                    for (int i = 0; i < miniFat.Length; i++) miniFat[i] = unchecked((int)U32(mf, i * 4));
                }
            }

            int SectorOffset(int s)
            {
                long off = (long)(s + 1) * sectorSize;
                if (s < 0 || off + sectorSize > d.Length) throw new IOException("Sektor di luar file");
                return (int)off;
            }

            byte[] Chain(int start, int size)
            {
                var o = new MemoryStream();
                int s = start, guard = 0;
                while (s >= 0 && s < fat.Length && guard++ < fat.Length + 1)
                {
                    int off = SectorOffset(s);
                    o.Write(d, off, sectorSize);
                    s = fat[s];
                    if (s == -2) break; // end of chain
                }
                byte[] b = o.ToArray();
                if (size >= 0 && size < b.Length) Array.Resize(ref b, size);
                return b;
            }

            public byte[] Stream(string name)
            {
                if (!entries.TryGetValue(name, out int[] e)) return null;
                int start = e[0], size = e[1];
                if (size >= miniCutoff) return Chain(start, size);
                var o = new MemoryStream();
                int s = start, guard = 0;
                while (s >= 0 && s < miniFat.Length && guard++ < miniFat.Length + 1)
                {
                    int off = s * miniSize;
                    if (off + miniSize > miniStream.Length) break;
                    o.Write(miniStream, off, miniSize);
                    s = miniFat[s];
                    if (s == -2) break;
                }
                byte[] b = o.ToArray();
                if (size < b.Length) Array.Resize(ref b, size);
                return b;
            }
        }

        static string Esc(string s)
        {
            var b = new StringBuilder(s.Length + 8);
            foreach (char c in s)
            {
                switch (c)
                {
                    case '&': b.Append("&amp;"); break;
                    case '<': b.Append("&lt;"); break;
                    case '>': b.Append("&gt;"); break;
                    case '"': b.Append("&quot;"); break;
                    default: b.Append(c); break;
                }
            }
            return b.ToString();
        }
    }
}
