using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.InteropServices;

namespace DocumentSlider
{
    public static class Kinds
    {
        public const int Image = 1, Pdf = 2, Doc = 4, All = 7;
    }

    /// <summary>One image / PDF / Word file on disk.</summary>
    public sealed class MediaItem : IEquatable<MediaItem>
    {
        static readonly HashSet<string> ImageExt = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        {
            ".jpg", ".jpeg", ".jpe", ".jfif", ".png", ".gif", ".bmp", ".dib", ".tif", ".tiff",
            ".webp", ".ico", ".heic", ".heif", ".avif", ".jxr", ".wdp"
        };

        public string Path { get; }
        public string Name { get; }
        public string Folder { get; }
        public int Kind { get; }
        public DateTime Modified { get; }
        public bool Exists { get; }

        MediaItem(string path, int kind, DateTime modified, bool exists)
        {
            Path = path;
            Name = System.IO.Path.GetFileName(path);
            Folder = System.IO.Path.GetDirectoryName(path) ?? "";
            Kind = kind;
            Modified = modified;
            Exists = exists;
        }

        public string Extension => System.IO.Path.GetExtension(Name).ToLowerInvariant();

        public static int KindOf(string name)
        {
            string ext = System.IO.Path.GetExtension(name);
            if (string.IsNullOrEmpty(ext)) return 0;
            if (ImageExt.Contains(ext)) return Kinds.Image;
            if (ext.Equals(".pdf", StringComparison.OrdinalIgnoreCase)) return Kinds.Pdf;
            if (ext.Equals(".doc", StringComparison.OrdinalIgnoreCase) || ext.Equals(".docx", StringComparison.OrdinalIgnoreCase))
                return Kinds.Doc;
            return 0;
        }

        /// <summary>Supported type and not a Word lock/temp file (~$xxx.docx).</summary>
        public static bool IsSupported(string name) => !name.StartsWith("~$", StringComparison.Ordinal) && KindOf(name) != 0;

        public static MediaItem FromPath(string path)
        {
            return FromPath(path, KindOf(path));
        }

        public static MediaItem FromPath(string path, int kind)
        {
            if (kind == 0) kind = KindOf(path);
            try
            {
                var fi = new FileInfo(path);
                return new MediaItem(path, kind, fi.Exists ? fi.LastWriteTime : DateTime.MinValue, fi.Exists);
            }
            catch
            {
                return new MediaItem(path, kind, DateTime.MinValue, false);
            }
        }

        [DllImport("shlwapi.dll", CharSet = CharSet.Unicode)]
        static extern int StrCmpLogicalW(string a, string b);

        /// <summary>Explorer-style natural order ("img2" before "img10"), case-insensitive.</summary>
        public static readonly Comparison<MediaItem> ByName = (a, b) =>
        {
            int c = StrCmpLogicalW(a.Name, b.Name);
            return c != 0 ? c : string.Compare(a.Path, b.Path, StringComparison.OrdinalIgnoreCase);
        };

        public static readonly Comparison<MediaItem> ByFolderThenName = (a, b) =>
        {
            int c = StrCmpLogicalW(a.Folder, b.Folder);
            return c != 0 ? c : ByName(a, b);
        };

        public bool Equals(MediaItem other) => other != null && string.Equals(Path, other.Path, StringComparison.OrdinalIgnoreCase);
        public override bool Equals(object obj) => Equals(obj as MediaItem);
        public override int GetHashCode() => StringComparer.OrdinalIgnoreCase.GetHashCode(Path);
        public override string ToString() => Path;
    }
}
