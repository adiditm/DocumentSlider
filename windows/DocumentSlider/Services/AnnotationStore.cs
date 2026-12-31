using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Windows.Media;

namespace DocumentSlider
{
    public sealed class AnnotationStroke
    {
        public string C { get; set; } = "#FFE53935";
        public double W { get; set; } = 0.007;
        public List<double[]> P { get; set; } = new List<double[]>();

        public AnnotationStroke Clone()
        {
            var copy = new AnnotationStroke { C = C, W = W };
            if (P != null)
            {
                foreach (var pt in P)
                {
                    if (pt != null && pt.Length >= 2)
                        copy.P.Add(new[] { pt[0], pt[1] });
                }
            }
            return copy;
        }
    }

    public sealed class AnnotationDoc
    {
        public string Doc { get; set; } = "";
        public Dictionary<string, List<AnnotationStroke>> Pages { get; set; } = new Dictionary<string, List<AnnotationStroke>>();
    }

    /// <summary>
    /// Non-destructive per-document annotation storage in %APPDATA%\DocumentSlider\annotations\&lt;sha256&gt;.json.
    /// </summary>
    public sealed class AnnotationStore
    {
        public static readonly AnnotationStore Instance = new AnnotationStore();

        readonly string dir = Path.Combine(Settings.DataDir, "annotations");
        readonly object sync = new object();
        readonly Dictionary<string, AnnotationDoc> cache = new Dictionary<string, AnnotationDoc>(StringComparer.Ordinal);
        readonly JsonSerializerOptions jsonOpts = new JsonSerializerOptions { PropertyNameCaseInsensitive = true };

        AnnotationStore() { }

        public static string KeyOf(string path)
        {
            if (string.IsNullOrEmpty(path)) return "";
            try { return Path.GetFullPath(path).ToLowerInvariant(); }
            catch { return path.ToLowerInvariant(); }
        }

        public List<AnnotationStroke> GetStrokes(string docKey, int page)
        {
            if (string.IsNullOrEmpty(docKey)) return new List<AnnotationStroke>();
            lock (sync)
            {
                var doc = EnsureLoaded(docKey);
                string pk = page.ToString(CultureInfo.InvariantCulture);
                if (!doc.Pages.TryGetValue(pk, out var list) || list == null || list.Count == 0)
                    return new List<AnnotationStroke>();
                var outList = new List<AnnotationStroke>(list.Count);
                foreach (var s in list) outList.Add(s.Clone());
                return outList;
            }
        }

        public void AddStroke(string docKey, int page, AnnotationStroke stroke)
        {
            if (string.IsNullOrEmpty(docKey) || stroke == null || stroke.P == null || stroke.P.Count == 0) return;
            lock (sync)
            {
                var doc = EnsureLoaded(docKey);
                string pk = page.ToString(CultureInfo.InvariantCulture);
                if (!doc.Pages.TryGetValue(pk, out var list) || list == null)
                {
                    list = new List<AnnotationStroke>();
                    doc.Pages[pk] = list;
                }
                list.Add(stroke.Clone());
                Save(docKey, doc);
            }
        }

        public bool Undo(string docKey, int page)
        {
            if (string.IsNullOrEmpty(docKey)) return false;
            lock (sync)
            {
                var doc = EnsureLoaded(docKey);
                string pk = page.ToString(CultureInfo.InvariantCulture);
                if (!doc.Pages.TryGetValue(pk, out var list) || list == null || list.Count == 0) return false;
                list.RemoveAt(list.Count - 1);
                if (list.Count == 0) doc.Pages.Remove(pk);
                Save(docKey, doc);
                return true;
            }
        }

        public bool Clear(string docKey, int page)
        {
            if (string.IsNullOrEmpty(docKey)) return false;
            lock (sync)
            {
                var doc = EnsureLoaded(docKey);
                string pk = page.ToString(CultureInfo.InvariantCulture);
                if (!doc.Pages.TryGetValue(pk, out var list) || list == null || list.Count == 0) return false;
                doc.Pages.Remove(pk);
                Save(docKey, doc);
                return true;
            }
        }

        public bool HasStrokes(string docKey, int page)
        {
            if (string.IsNullOrEmpty(docKey)) return false;
            lock (sync)
            {
                var doc = EnsureLoaded(docKey);
                string pk = page.ToString(CultureInfo.InvariantCulture);
                return doc.Pages.TryGetValue(pk, out var list) && list != null && list.Count > 0;
            }
        }

        public void RotateStrokes(string docKey, int pageOrAll, int deltaDeg)
        {
            int deg = ((deltaDeg % 360) + 360) % 360;
            if (string.IsNullOrEmpty(docKey) || deg == 0) return;
            lock (sync)
            {
                var doc = EnsureLoaded(docKey);
                if (doc.Pages.Count == 0) return;
                bool changed = false;
                foreach (var kv in doc.Pages)
                {
                    if (pageOrAll >= 0 && kv.Key != pageOrAll.ToString(CultureInfo.InvariantCulture)) continue;
                    if (kv.Value == null || kv.Value.Count == 0) continue;
                    foreach (var s in kv.Value)
                    {
                        if (s?.P == null) continue;
                        foreach (var pt in s.P)
                        {
                            if (pt == null || pt.Length < 2) continue;
                            double x = pt[0], y = pt[1];
                            if (deg == 90) { pt[0] = Math.Max(0, Math.Min(1, 1.0 - y)); pt[1] = Math.Max(0, Math.Min(1, x)); }
                            else if (deg == 180) { pt[0] = Math.Max(0, Math.Min(1, 1.0 - x)); pt[1] = Math.Max(0, Math.Min(1, 1.0 - y)); }
                            else if (deg == 270) { pt[0] = Math.Max(0, Math.Min(1, y)); pt[1] = Math.Max(0, Math.Min(1, 1.0 - x)); }
                        }
                    }
                    changed = true;
                }
                if (changed) Save(docKey, doc);
            }
        }

        AnnotationDoc EnsureLoaded(string docKey)
        {
            if (cache.TryGetValue(docKey, out var doc)) return doc;
            doc = LoadFromDisk(docKey);
            cache[docKey] = doc;
            return doc;
        }

        string FilePathFor(string docKey) => Path.Combine(dir, Sha256Hex(docKey) + ".json");

        AnnotationDoc LoadFromDisk(string docKey)
        {
            string file = FilePathFor(docKey);
            try
            {
                if (File.Exists(file))
                {
                    var doc = JsonSerializer.Deserialize<AnnotationDoc>(File.ReadAllText(file, Encoding.UTF8), jsonOpts);
                    if (doc != null)
                    {
                        if (doc.Pages == null) doc.Pages = new Dictionary<string, List<AnnotationStroke>>();
                        return doc;
                    }
                }
            }
            catch { }
            return new AnnotationDoc { Doc = docKey };
        }

        void Save(string docKey, AnnotationDoc doc)
        {
            string file = FilePathFor(docKey);
            try
            {
                if (doc.Pages.Count == 0)
                {
                    if (File.Exists(file)) File.Delete(file);
                    return;
                }
                Directory.CreateDirectory(dir);
                string tmp = file + ".tmp";
                File.WriteAllText(tmp, JsonSerializer.Serialize(doc, jsonOpts), new UTF8Encoding(false));
                if (File.Exists(file)) File.Replace(tmp, file, null);
                else File.Move(tmp, file);
            }
            catch { }
        }

        public static Color ParseColor(string hex)
        {
            if (string.IsNullOrWhiteSpace(hex)) return Color.FromRgb(0xE5, 0x39, 0x35);
            try
            {
                var obj = ColorConverter.ConvertFromString(hex.Trim());
                if (obj is Color c) return c;
            }
            catch { }
            return Color.FromRgb(0xE5, 0x39, 0x35);
        }

        public static string ToHex(Color c) => $"#{c.A:X2}{c.R:X2}{c.G:X2}{c.B:X2}";

        static string Sha256Hex(string input)
        {
            using (var sha = SHA256.Create())
            {
                byte[] bytes = sha.ComputeHash(Encoding.UTF8.GetBytes(input));
                var sb = new StringBuilder(bytes.Length * 2);
                foreach (byte b in bytes) sb.Append(b.ToString("x2", CultureInfo.InvariantCulture));
                return sb.ToString();
            }
        }
    }
}
