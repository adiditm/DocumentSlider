using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>
    /// Permanently rotates images and PDF documents on disk.
    /// - Images are decoded (respecting EXIF orientation), rotated clockwise, and written back atomically.
    /// - PDFs are rotated losslessly by appending an incremental update with updated /Rotate entries.
    /// </summary>
    public static class MediaRotator
    {
        const int MaxPdfBytes = 96 * 1024 * 1024;
        static readonly Encoding Latin1 = Encoding.Latin1;

        public static bool CanRotate(MediaItem item) => item != null && item.Kind != Kinds.Doc && item.Exists;

        /// <summary>
        /// Permanently rotates <paramref name="item"/> clockwise by <paramref name="deltaDeg"/> (90/180/270) on disk.
        /// For PDFs, <paramref name="pageOrAll"/> &lt; 0 rotates every page; &gt;= 0 rotates only that 0-based page.
        /// </summary>
        public static async Task RotateAsync(MediaItem item, int pageOrAll, int deltaDeg)
        {
            int deg = ((deltaDeg % 360) + 360) % 360;
            if (deg == 0) return;
            if (item == null || item.Kind == Kinds.Doc)
                throw new InvalidOperationException("Dokumen Word tidak dapat diputar.");
            if (!File.Exists(item.Path))
                throw new FileNotFoundException("File tidak ditemukan.", item.Path);

            if (item.Kind == Kinds.Pdf)
            {
                PdfDoc.InvalidateCache(item.Path);
                await Task.Run(() => RotatePdf(item.Path, pageOrAll, deg));
                PdfDoc.InvalidateCache(item.Path);
            }
            else
            {
                await Task.Run(() => RotateImage(item.Path, deg));
            }

            Thumbs.Invalidate(item.Path);
            AnnotationStore.Instance.RotateStrokes(
                AnnotationStore.KeyOf(item.Path),
                item.Kind == Kinds.Pdf ? pageOrAll : -1,
                deg);
        }

        static void RotateImage(string path, int deg)
        {
            BitmapSource src = ImageLoader.LoadFullOriented(path);
            if (src == null) throw new InvalidDataException("Tidak dapat membaca gambar.");

            var rotated = new TransformedBitmap(src, new RotateTransform(deg));
            BitmapEncoder encoder = CreateEncoder(path);
            encoder.Frames.Add(BitmapFrame.Create(rotated));

            byte[] data;
            using (var ms = new MemoryStream())
            {
                encoder.Save(ms);
                data = ms.ToArray();
            }
            WriteFileAtomic(path, data);
        }

        static BitmapEncoder CreateEncoder(string path)
        {
            string ext = Path.GetExtension(path)?.ToLowerInvariant() ?? "";
            switch (ext)
            {
                case ".png": return new PngBitmapEncoder();
                case ".bmp": return new BmpBitmapEncoder();
                case ".tif":
                case ".tiff": return new TiffBitmapEncoder();
                case ".gif": return new GifBitmapEncoder();
                default: return new JpegBitmapEncoder { QualityLevel = 95 };
            }
        }

        static void RotatePdf(string path, int pageOrAll, int deg)
        {
            var fi = new FileInfo(path);
            if (fi.Length > MaxPdfBytes)
                throw new IOException("Ukuran file PDF terlalu besar.");
            byte[] orig = File.ReadAllBytes(path);
            byte[] updated = PdfPatcher.Rotate(orig, pageOrAll, deg);
            WriteFileAtomic(path, updated);
        }

        static void WriteFileAtomic(string targetPath, byte[] data)
        {
            string dir = Path.GetDirectoryName(targetPath) ?? ".";
            string tmp = Path.Combine(dir, "." + Path.GetFileName(targetPath) + ".rot.tmp");
            try
            {
                using (var fs = new FileStream(tmp, FileMode.Create, FileAccess.Write, FileShare.None))
                {
                    fs.Write(data, 0, data.Length);
                    fs.Flush(true);
                }

                try
                {
                    File.Replace(tmp, targetPath, null, true);
                }
                catch
                {
                    File.WriteAllBytes(targetPath, data);
                }
            }
            finally
            {
                try { if (File.Exists(tmp)) File.Delete(tmp); } catch { }
            }
        }

        // ------------------------------------------------------------------ PDF lossless incremental /Rotate patcher

        sealed class PdfPatcher
        {
            readonly byte[] bytes;
            readonly string text;
            readonly Dictionary<int, int> objOffsets = new Dictionary<int, int>();
            readonly Dictionary<int, (int StmObj, int Index)> compressedObjs = new Dictionary<int, (int, int)>();
            readonly Dictionary<int, byte[]> objStmCache = new Dictionary<int, byte[]>();
            int rootObjNum = -1;
            int prevSize = 0;
            long lastXrefOffset = -1;
            bool lastIsXRefStream = false;

            PdfPatcher(byte[] bytes)
            {
                this.bytes = bytes;
                this.text = Latin1.GetString(bytes);
            }

            public static byte[] Rotate(byte[] pdfBytes, int pageOrAll, int deltaDeg)
            {
                var p = new PdfPatcher(pdfBytes);
                p.ParseXrefChain();
                var pages = p.CollectPages();
                if (pages.Count == 0) throw new InvalidDataException("Halaman PDF tidak ditemukan.");

                var targets = new List<PageInfo>();
                if (pageOrAll < 0) targets.AddRange(pages);
                else if (pageOrAll < pages.Count) targets.Add(pages[pageOrAll]);
                else throw new ArgumentOutOfRangeException(nameof(pageOrAll), "Indeks halaman di luar jangkauan.");

                return p.BuildIncrementalUpdate(targets, deltaDeg);
            }

            void ParseXrefChain()
            {
                int sx = text.LastIndexOf("startxref", StringComparison.Ordinal);
                if (sx < 0) throw new InvalidDataException("PDF tidak valid: startxref tidak ditemukan.");
                int pos = SkipWs(text, sx + "startxref".Length);
                int endNum = ReadIntEnd(text, pos);
                if (endNum <= pos) throw new InvalidDataException("PDF tidak valid: offset startxref rusak.");
                lastXrefOffset = long.Parse(text.Substring(pos, endNum - pos), CultureInfo.InvariantCulture);

                long cur = lastXrefOffset;
                bool first = true;
                var visited = new HashSet<long>();
                while (cur > 0 && cur < bytes.Length && visited.Add(cur))
                {
                    int p = SkipWs(text, (int)cur);
                    if (StartsWithAt(text, "xref", p))
                    {
                        if (first) lastIsXRefStream = false;
                        cur = ParseClassicXref(p);
                    }
                    else
                    {
                        if (first) lastIsXRefStream = true;
                        cur = ParseXrefStream(p);
                    }
                    first = false;
                }
                if (rootObjNum <= 0) throw new InvalidDataException("PDF tidak valid: /Root tidak ditemukan.");
            }

            long ParseClassicXref(int p)
            {
                p = SkipWs(text, p + 4);
                while (p < text.Length && !StartsWithAt(text, "trailer", p))
                {
                    int s1 = ReadIntEnd(text, p);
                    if (s1 <= p) break;
                    int firstObj = int.Parse(text.Substring(p, s1 - p), CultureInfo.InvariantCulture);
                    p = SkipWs(text, s1);
                    int s2 = ReadIntEnd(text, p);
                    if (s2 <= p) break;
                    int count = int.Parse(text.Substring(p, s2 - p), CultureInfo.InvariantCulture);
                    p = SkipWs(text, s2);
                    for (int i = 0; i < count; i++)
                    {
                        int offEnd = ReadIntEnd(text, p);
                        long off = long.Parse(text.Substring(p, offEnd - p), CultureInfo.InvariantCulture);
                        p = SkipWs(text, offEnd);
                        int genEnd = ReadIntEnd(text, p);
                        p = SkipWs(text, genEnd);
                        char kind = p < text.Length ? text[p] : 'f';
                        if (p < text.Length) p++;
                        p = SkipWs(text, p);
                        int objNum = firstObj + i;
                        if (kind == 'n' && off > 0 && !objOffsets.ContainsKey(objNum) && !compressedObjs.ContainsKey(objNum))
                            objOffsets[objNum] = (int)off;
                    }
                }

                int tr = text.IndexOf("trailer", p, StringComparison.Ordinal);
                if (tr < 0) return -1;
                int dictStart = text.IndexOf("<<", tr, StringComparison.Ordinal);
                if (dictStart < 0) return -1;
                int dictEnd = FindDictEnd(text, dictStart);
                if (dictEnd < 0) return -1;
                string trailer = text.Substring(dictStart, dictEnd - dictStart);
                if (HasTopKey(trailer, "/Encrypt"))
                    throw new InvalidOperationException("PDF terenkripsi tidak dapat diputar.");
                if (rootObjNum <= 0) rootObjNum = ExtractRef(trailer, "/Root");
                int sz = ExtractInt(trailer, "/Size", -1);
                if (sz > prevSize) prevSize = sz;
                return ExtractInt(trailer, "/Prev", -1);
            }

            long ParseXrefStream(int p)
            {
                int dictStart = text.IndexOf("<<", p, StringComparison.Ordinal);
                if (dictStart < 0) throw new InvalidDataException("Stream XRef tidak valid.");
                int dictEnd = FindDictEnd(text, dictStart);
                if (dictEnd < 0) throw new InvalidDataException("Dict stream XRef tidak valid.");
                string dict = text.Substring(dictStart, dictEnd - dictStart);
                if (HasTopKey(dict, "/Encrypt"))
                    throw new InvalidOperationException("PDF terenkripsi tidak dapat diputar.");
                if (rootObjNum <= 0) rootObjNum = ExtractRef(dict, "/Root");
                int sz = ExtractInt(dict, "/Size", -1);
                if (sz > prevSize) prevSize = sz;
                int len = ExtractInt(dict, "/Length", -1);
                if (len < 0) throw new InvalidDataException("Stream XRef tidak memiliki /Length.");

                int st = text.IndexOf("stream", dictEnd, StringComparison.Ordinal);
                if (st < 0) throw new InvalidDataException("Keyword stream XRef tidak ditemukan.");
                int dataStart = st + 6;
                if (dataStart < bytes.Length && bytes[dataStart] == '\r') dataStart++;
                if (dataStart < bytes.Length && bytes[dataStart] == '\n') dataStart++;
                byte[] raw = SliceStream(dataStart, len, dict);

                int[] w = ExtractIntArray(dict, "/W");
                if (w == null || w.Length != 3) throw new InvalidDataException("/W pada XRef tidak valid.");
                int recSize = w[0] + w[1] + w[2];
                int[] idx = ExtractIntArray(dict, "/Index");
                if (idx == null || idx.Length < 2)
                    idx = new[] { 0, sz > 0 ? sz : (recSize > 0 ? raw.Length / recSize : 0) };

                int pos = 0;
                for (int pair = 0; pair + 1 < idx.Length && pos + recSize <= raw.Length; pair += 2)
                {
                    int startObj = idx[pair];
                    int count = idx[pair + 1];
                    for (int i = 0; i < count && pos + recSize <= raw.Length; i++)
                    {
                        long f0 = w[0] == 0 ? 1 : ReadUnsignedBE(raw, pos, w[0]);
                        long f1 = ReadUnsignedBE(raw, pos + w[0], w[1]);
                        long f2 = ReadUnsignedBE(raw, pos + w[0] + w[1], w[2]);
                        pos += recSize;
                        int objNum = startObj + i;
                        if (!objOffsets.ContainsKey(objNum) && !compressedObjs.ContainsKey(objNum))
                        {
                            if (f0 == 1 && f1 > 0) objOffsets[objNum] = (int)f1;
                            else if (f0 == 2) compressedObjs[objNum] = ((int)f1, (int)f2);
                        }
                    }
                }
                return ExtractInt(dict, "/Prev", -1);
            }

            byte[] SliceStream(int dataStart, int len, string dict)
            {
                if (dataStart + len > bytes.Length) throw new InvalidDataException("Stream PDF terpotong.");
                byte[] raw = new byte[len];
                Buffer.BlockCopy(bytes, dataStart, raw, 0, len);
                if (dict.Contains("/FlateDecode", StringComparison.Ordinal))
                    raw = Inflate(raw);

                int pred = ExtractInt(dict, "/Predictor", 1);
                if (pred >= 10)
                {
                    int cols = ExtractInt(dict, "/Columns", 1);
                    raw = UnfilterPng(raw, cols);
                }
                return raw;
            }

            static byte[] Inflate(byte[] input)
            {
                using (var ms = new MemoryStream(input))
                using (var z = new ZLibStream(ms, CompressionMode.Decompress))
                using (var outMs = new MemoryStream(input.Length * 2))
                {
                    z.CopyTo(outMs);
                    return outMs.ToArray();
                }
            }

            static byte[] UnfilterPng(byte[] input, int cols)
            {
                int stride = cols + 1;
                if (cols <= 0 || input.Length % stride != 0) return input;
                int rows = input.Length / stride;
                byte[] output = new byte[rows * cols];
                for (int r = 0; r < rows; r++)
                {
                    int filter = input[r * stride] & 0xFF;
                    int srcOff = r * stride + 1;
                    int dstOff = r * cols;
                    for (int c = 0; c < cols; c++)
                    {
                        int x = input[srcOff + c] & 0xFF;
                        int a = c > 0 ? (output[dstOff + c - 1] & 0xFF) : 0;
                        int b = r > 0 ? (output[dstOff - cols + c] & 0xFF) : 0;
                        int upLeft = (r > 0 && c > 0) ? (output[dstOff - cols + c - 1] & 0xFF) : 0;
                        int val = filter switch
                        {
                            0 => x,
                            1 => (x + a) & 0xFF,
                            2 => (x + b) & 0xFF,
                            3 => (x + ((a + b) >> 1)) & 0xFF,
                            4 => (x + Paeth(a, b, upLeft)) & 0xFF,
                            _ => x
                        };
                        output[dstOff + c] = (byte)val;
                    }
                }
                return output;
            }

            static int Paeth(int a, int b, int c)
            {
                int p = a + b - c;
                int pa = Math.Abs(p - a), pb = Math.Abs(p - b), pc = Math.Abs(p - c);
                if (pa <= pb && pa <= pc) return a;
                return pb <= pc ? b : c;
            }

            string GetDict(int objNum)
            {
                if (objOffsets.TryGetValue(objNum, out int off))
                {
                    int dStart = text.IndexOf("<<", off, StringComparison.Ordinal);
                    if (dStart < 0) throw new InvalidDataException("Dict objek " + objNum + " tidak ditemukan.");
                    int dEnd = FindDictEnd(text, dStart);
                    if (dEnd < 0) throw new InvalidDataException("Dict objek " + objNum + " tidak tertutup.");
                    return text.Substring(dStart, dEnd - dStart);
                }
                if (compressedObjs.TryGetValue(objNum, out var comp))
                    return ExtractCompressedDict(comp.StmObj, comp.Index);
                throw new InvalidDataException("Objek " + objNum + " tidak ditemukan di xref.");
            }

            string ExtractCompressedDict(int stmObjNum, int indexInStm)
            {
                if (!objOffsets.TryGetValue(stmObjNum, out int stmOff))
                    throw new InvalidDataException("ObjStm " + stmObjNum + " tidak ditemukan.");
                int dStart = text.IndexOf("<<", stmOff, StringComparison.Ordinal);
                int dEnd = FindDictEnd(text, dStart);
                string dict = text.Substring(dStart, dEnd - dStart);
                int n = ExtractInt(dict, "/N", 0);
                int first = ExtractInt(dict, "/First", 0);
                if (!objStmCache.TryGetValue(stmObjNum, out byte[] stm))
                {
                    int len = ExtractInt(dict, "/Length", -1);
                    int st = text.IndexOf("stream", dEnd, StringComparison.Ordinal);
                    int dataStart = st + 6;
                    if (dataStart < bytes.Length && bytes[dataStart] == '\r') dataStart++;
                    if (dataStart < bytes.Length && bytes[dataStart] == '\n') dataStart++;
                    stm = SliceStream(dataStart, len, dict);
                    objStmCache[stmObjNum] = stm;
                }

                string stmTxt = Latin1.GetString(stm);
                string header = stmTxt.Substring(0, Math.Min(first, stmTxt.Length));
                var tok = new ScannerTok(header);
                int[] rels = new int[n];
                for (int i = 0; i < n; i++)
                {
                    tok.NextInt();
                    rels[i] = tok.NextInt();
                }

                int objStart = first + rels[indexInStm];
                int objEnd = indexInStm + 1 < n ? first + rels[indexInStm + 1] : stmTxt.Length;
                string slice = stmTxt.Substring(objStart, objEnd - objStart);
                int odStart = slice.IndexOf("<<", StringComparison.Ordinal);
                int odEnd = FindDictEnd(slice, odStart);
                return slice.Substring(odStart, odEnd - odStart);
            }

            List<PageInfo> CollectPages()
            {
                string catalog = GetDict(rootObjNum);
                int pagesObj = ExtractRef(catalog, "/Pages");
                if (pagesObj <= 0) throw new InvalidDataException("PDF tidak valid: /Pages tidak ditemukan.");
                var outList = new List<PageInfo>();
                WalkPages(pagesObj, 0, outList, new HashSet<int>());
                return outList;
            }

            void WalkPages(int objNum, int inheritedRot, List<PageInfo> outList, HashSet<int> seen)
            {
                if (!seen.Add(objNum)) return;
                string dict = GetDict(objNum);
                int rot = ExtractTopInt(dict, "/Rotate", inheritedRot);
                rot = ((rot % 360) + 360) % 360;
                var kids = ExtractKids(dict);
                if (kids.Count > 0)
                {
                    foreach (int kid in kids) WalkPages(kid, rot, outList, seen);
                }
                else
                {
                    outList.Add(new PageInfo(objNum, dict, rot));
                }
            }

            byte[] BuildIncrementalUpdate(List<PageInfo> targets, int deltaDeg)
            {
                using (var outMs = new MemoryStream(bytes.Length + targets.Count * 512 + 512))
                {
                    outMs.Write(bytes, 0, bytes.Length);
                    if (bytes.Length == 0 || (bytes[bytes.Length - 1] != '\n' && bytes[bytes.Length - 1] != '\r'))
                        outMs.WriteByte((byte)'\n');

                    var newOffsets = new SortedDictionary<int, int>();
                    int maxObj = Math.Max(1, prevSize - 1);
                    foreach (var pi in targets)
                    {
                        int newRot = ((pi.CurrentRot + deltaDeg) % 360 + 360) % 360;
                        string newDict = SetTopRotate(pi.Dict, newRot);
                        int off = (int)outMs.Position;
                        newOffsets[pi.ObjNum] = off;
                        if (pi.ObjNum > maxObj) maxObj = pi.ObjNum;
                        byte[] objBytes = Latin1.GetBytes(pi.ObjNum + " 0 obj\n" + newDict + "\nendobj\n");
                        outMs.Write(objBytes, 0, objBytes.Length);
                    }

                    int xrefOffset = (int)outMs.Position;
                    if (!lastIsXRefStream)
                    {
                        int newSize = Math.Max(prevSize, maxObj + 1);
                        var xr = new StringBuilder();
                        xr.Append("xref\n0 1\n0000000000 65535 f \n");
                        foreach (var kv in newOffsets)
                        {
                            xr.Append(kv.Key.ToString(CultureInfo.InvariantCulture)).Append(" 1\n");
                            xr.Append(kv.Value.ToString("0000000000", CultureInfo.InvariantCulture)).Append(" 00000 n \n");
                        }
                        xr.Append("trailer\n<< /Size ").Append(newSize.ToString(CultureInfo.InvariantCulture))
                          .Append(" /Root ").Append(rootObjNum.ToString(CultureInfo.InvariantCulture)).Append(" 0 R")
                          .Append(" /Prev ").Append(lastXrefOffset.ToString(CultureInfo.InvariantCulture)).Append(" >>\n")
                          .Append("startxref\n").Append(xrefOffset.ToString(CultureInfo.InvariantCulture)).Append("\n%%EOF\n");
                        byte[] xb = Latin1.GetBytes(xr.ToString());
                        outMs.Write(xb, 0, xb.Length);
                    }
                    else
                    {
                        int xrefObjNum = Math.Max(prevSize, maxObj + 1);
                        int totalSize = xrefObjNum + 1;
                        newOffsets[xrefObjNum] = xrefOffset;

                        byte[] sb;
                        var indexArr = new StringBuilder("[");
                        using (var xs = new MemoryStream())
                        {
                            foreach (var kv in newOffsets)
                            {
                                if (indexArr.Length > 1) indexArr.Append(' ');
                                indexArr.Append(kv.Key.ToString(CultureInfo.InvariantCulture)).Append(" 1");
                                xs.WriteByte(1);
                                int v = kv.Value;
                                xs.WriteByte((byte)((v >> 24) & 0xFF));
                                xs.WriteByte((byte)((v >> 16) & 0xFF));
                                xs.WriteByte((byte)((v >> 8) & 0xFF));
                                xs.WriteByte((byte)(v & 0xFF));
                                xs.WriteByte(0);
                                xs.WriteByte(0);
                            }
                            indexArr.Append(']');
                            sb = xs.ToArray();
                        }

                        string hdr = xrefObjNum.ToString(CultureInfo.InvariantCulture)
                            + " 0 obj\n<< /Type /XRef /Size " + totalSize.ToString(CultureInfo.InvariantCulture)
                            + " /Root " + rootObjNum.ToString(CultureInfo.InvariantCulture) + " 0 R"
                            + " /Prev " + lastXrefOffset.ToString(CultureInfo.InvariantCulture)
                            + " /W [1 4 2] /Index " + indexArr
                            + " /Length " + sb.Length.ToString(CultureInfo.InvariantCulture) + " >>\nstream\n";
                        byte[] hb = Latin1.GetBytes(hdr);
                        outMs.Write(hb, 0, hb.Length);
                        outMs.Write(sb, 0, sb.Length);
                        byte[] fb = Latin1.GetBytes("\nendstream\nendobj\nstartxref\n" + xrefOffset.ToString(CultureInfo.InvariantCulture) + "\n%%EOF\n");
                        outMs.Write(fb, 0, fb.Length);
                    }
                    return outMs.ToArray();
                }
            }

            readonly struct PageInfo
            {
                public PageInfo(int objNum, string dict, int currentRot)
                {
                    ObjNum = objNum;
                    Dict = dict;
                    CurrentRot = currentRot;
                }
                public int ObjNum { get; }
                public string Dict { get; }
                public int CurrentRot { get; }
            }

            // ---- PDF lexical helpers

            static bool StartsWithAt(string s, string prefix, int index)
                => index >= 0 && index + prefix.Length <= s.Length && string.CompareOrdinal(s, index, prefix, 0, prefix.Length) == 0;

            static int SkipWs(string s, int i)
            {
                while (i < s.Length)
                {
                    char c = s[i];
                    if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\f' || c == '\0') i++;
                    else break;
                }
                return i;
            }

            static int ReadIntEnd(string s, int i)
            {
                if (i < s.Length && (s[i] == '+' || s[i] == '-')) i++;
                while (i < s.Length && char.IsDigit(s[i])) i++;
                return i;
            }

            static long ReadUnsignedBE(byte[] b, int off, int len)
            {
                long v = 0;
                for (int i = 0; i < len; i++) v = (v << 8) | (uint)b[off + i];
                return v;
            }

            static int FindDictEnd(string s, int start)
            {
                if (start < 0 || start + 1 >= s.Length) return -1;
                int depth = 0, i = start;
                while (i < s.Length)
                {
                    char c = s[i];
                    if (c == '(') { i = SkipLiteralString(s, i); continue; }
                    if (c == '<')
                    {
                        if (i + 1 < s.Length && s[i + 1] == '<') { depth++; i += 2; continue; }
                        i = SkipHexString(s, i);
                        continue;
                    }
                    if (c == '>' && i + 1 < s.Length && s[i + 1] == '>')
                    {
                        depth--;
                        i += 2;
                        if (depth == 0) return i;
                        continue;
                    }
                    i++;
                }
                return -1;
            }

            static int SkipLiteralString(string s, int i)
            {
                int p = 0;
                while (i < s.Length)
                {
                    char c = s[i++];
                    if (c == '\\') { if (i < s.Length) i++; }
                    else if (c == '(') p++;
                    else if (c == ')') { p--; if (p <= 0) return i; }
                }
                return i;
            }

            static int SkipHexString(string s, int i)
            {
                i++;
                while (i < s.Length && s[i++] != '>') { }
                return i;
            }

            static bool HasTopKey(string dict, string key) => FindTopKeyValueStart(dict, key) >= 0;

            static int FindTopKeyValueStart(string dict, string key)
            {
                int depth = 0, i = 0;
                while (i < dict.Length)
                {
                    char c = dict[i];
                    if (c == '(') i = SkipLiteralString(dict, i);
                    else if (c == '<')
                    {
                        if (i + 1 < dict.Length && dict[i + 1] == '<') { depth++; i += 2; }
                        else i = SkipHexString(dict, i);
                    }
                    else if (c == '>' && i + 1 < dict.Length && dict[i + 1] == '>')
                    {
                        depth--;
                        i += 2;
                    }
                    else if (depth == 1 && c == '/' && StartsWithAt(dict, key, i))
                    {
                        int end = i + key.Length;
                        if (end >= dict.Length || IsDelimOrWs(dict[end])) return SkipWs(dict, end);
                        i++;
                    }
                    else i++;
                }
                return -1;
            }

            static bool IsDelimOrWs(char c)
                => c <= ' ' || c == '/' || c == '[' || c == ']' || c == '<' || c == '>' || c == '(' || c == ')';

            static int ExtractRef(string dict, string key)
            {
                int v = FindTopKeyValueStart(dict, key);
                if (v < 0) return -1;
                int e = ReadIntEnd(dict, v);
                if (e <= v) return -1;
                return int.Parse(dict.Substring(v, e - v), CultureInfo.InvariantCulture);
            }

            static int ExtractInt(string dict, string key, int def)
            {
                var m = Regex.Match(dict, Regex.Escape(key) + @"\s+([+-]?\d+)");
                return m.Success ? int.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture) : def;
            }

            static int ExtractTopInt(string dict, string key, int def)
            {
                int v = FindTopKeyValueStart(dict, key);
                if (v < 0) return def;
                int e = ReadIntEnd(dict, v);
                if (e <= v) return def;
                return int.Parse(dict.Substring(v, e - v), CultureInfo.InvariantCulture);
            }

            static int[] ExtractIntArray(string dict, string key)
            {
                int v = FindTopKeyValueStart(dict, key);
                if (v < 0 || v >= dict.Length || dict[v] != '[') return null;
                int close = dict.IndexOf(']', v);
                if (close < 0) return null;
                string inside = dict.Substring(v + 1, close - (v + 1)).Trim();
                if (inside.Length == 0) return Array.Empty<int>();
                string[] parts = Regex.Split(inside, @"\s+");
                int[] res = new int[parts.Length];
                for (int i = 0; i < parts.Length; i++)
                    res[i] = int.Parse(parts[i], CultureInfo.InvariantCulture);
                return res;
            }

            static List<int> ExtractKids(string dict)
            {
                var res = new List<int>();
                int v = FindTopKeyValueStart(dict, "/Kids");
                if (v < 0 || v >= dict.Length || dict[v] != '[') return res;
                int close = dict.IndexOf(']', v);
                if (close < 0) return res;
                foreach (Match m in Regex.Matches(dict.Substring(v + 1, close - (v + 1)), @"(\d+)\s+\d+\s+R"))
                    res.Add(int.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture));
                return res;
            }

            static string SetTopRotate(string dict, int newRot)
            {
                int valStart = FindTopKeyValueStart(dict, "/Rotate");
                if (valStart >= 0)
                {
                    int valEnd = ReadIntEnd(dict, valStart);
                    if (valEnd > valStart)
                        return dict.Substring(0, valStart) + newRot.ToString(CultureInfo.InvariantCulture) + dict.Substring(valEnd);
                }
                int open = dict.IndexOf("<<", StringComparison.Ordinal);
                if (open >= 0)
                    return dict.Substring(0, open + 2) + "/Rotate " + newRot.ToString(CultureInfo.InvariantCulture) + " " + dict.Substring(open + 2);
                return dict;
            }

            sealed class ScannerTok
            {
                readonly string s;
                int i;
                public ScannerTok(string s) { this.s = s; }
                public int NextInt()
                {
                    i = SkipWs(s, i);
                    int e = ReadIntEnd(s, i);
                    int v = int.Parse(s.Substring(i, e - i), CultureInfo.InvariantCulture);
                    i = e;
                    return v;
                }
            }
        }
    }
}
