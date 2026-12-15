using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;

namespace DocumentSlider
{
    /// <summary>Finds images / PDFs / Word files on disk (like the gallery app of a phone).</summary>
    public static class MediaScanner
    {
        static readonly HashSet<string> AlwaysSkip = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "AppData", "node_modules", "$Recycle.Bin", "System Volume Information", "$WinREAgent", "Config.Msi" };

        static readonly HashSet<string> DriveRootSkip = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        { "Windows", "Program Files", "Program Files (x86)", "ProgramData", "Recovery", "PerfLogs" };

        static readonly Dictionary<string, KeyValuePair<DateTime, List<MediaItem>>> Cache =
            new Dictionary<string, KeyValuePair<DateTime, List<MediaItem>>>();

        public static List<MediaItem> Scan(IEnumerable<string> roots, bool recursive, CancellationToken ct, IProgress<int> progress = null)
        {
            var found = new Dictionary<string, MediaItem>(StringComparer.OrdinalIgnoreCase);
            foreach (string root in roots)
            {
                bool driveRoot = string.Equals(Path.GetPathRoot(root), root, StringComparison.OrdinalIgnoreCase);
                Walk(root, 0, recursive, driveRoot, found, ct, progress);
            }
            return found.Values.ToList();
        }

        /// <summary>Same as Scan but remembers the result for 2 minutes (the picker is opened often).</summary>
        public static List<MediaItem> ScanCached(IList<string> roots, bool recursive, bool force, CancellationToken ct, IProgress<int> progress)
        {
            string key = string.Join("|", roots) + "#" + recursive;
            lock (Cache)
            {
                if (!force && Cache.TryGetValue(key, out var hit) && DateTime.UtcNow - hit.Key < TimeSpan.FromMinutes(2))
                    return hit.Value.Where(m => File.Exists(m.Path)).ToList();
            }
            var list = Scan(roots, recursive, ct, progress);
            lock (Cache) Cache[key] = new KeyValuePair<DateTime, List<MediaItem>>(DateTime.UtcNow, list);
            return list;
        }

        static void Walk(string dir, int depth, bool recursive, bool driveRoot, Dictionary<string, MediaItem> found,
            CancellationToken ct, IProgress<int> progress)
        {
            if (depth > 18) return;
            ct.ThrowIfCancellationRequested();
            try
            {
                foreach (string f in Directory.EnumerateFiles(dir))
                {
                    if (!MediaItem.IsSupported(Path.GetFileName(f))) continue;
                    found[f] = MediaItem.FromPath(f);
                }
            }
            catch (OperationCanceledException) { throw; }
            catch { return; }
            progress?.Report(found.Count);
            if (!recursive) return;

            IEnumerable<string> dirs;
            try { dirs = Directory.EnumerateDirectories(dir); }
            catch { return; }
            foreach (string d in dirs)
            {
                string n = Path.GetFileName(d);
                if (n.StartsWith(".") || AlwaysSkip.Contains(n) || (depth == 0 && driveRoot && DriveRootSkip.Contains(n))) continue;
                try
                {
                    if ((File.GetAttributes(d) & FileAttributes.Hidden) != 0) continue;
                }
                catch { continue; }
                Walk(d, depth + 1, true, false, found, ct, progress);
            }
        }

        [DllImport("shell32.dll")]
        static extern int SHGetKnownFolderPath([MarshalAs(UnmanagedType.LPStruct)] Guid rfid, uint flags, IntPtr token, out IntPtr path);

        static string KnownFolder(Guid id)
        {
            try
            {
                if (SHGetKnownFolderPath(id, 0, IntPtr.Zero, out IntPtr p) == 0)
                {
                    string s = Marshal.PtrToStringUni(p);
                    Marshal.FreeCoTaskMem(p);
                    return s;
                }
            }
            catch { }
            return null;
        }

        public static string DownloadsFolder => KnownFolder(new Guid("374DE290-123F-4565-9164-39C4925E467B"));

        /// <summary>Gallery-style search locations: Pictures, Documents, Desktop, Downloads, OneDrive + user-added folders.</summary>
        public static List<string> DefaultRoots(bool allDrives)
        {
            var r = new List<string>();
            void Add(string p)
            {
                if (!string.IsNullOrEmpty(p) && Directory.Exists(p)) r.Add(p.TrimEnd('\\') + (p.Length <= 3 ? "\\" : ""));
            }
            if (allDrives)
            {
                foreach (var d in DriveInfo.GetDrives())
                {
                    try
                    {
                        if (d.IsReady && (d.DriveType == DriveType.Fixed || d.DriveType == DriveType.Removable))
                            Add(d.RootDirectory.FullName);
                    }
                    catch { }
                }
            }
            else
            {
                Add(Environment.GetFolderPath(Environment.SpecialFolder.MyPictures));
                Add(Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments));
                Add(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory));
                Add(DownloadsFolder);
                Add(Environment.GetEnvironmentVariable("OneDrive"));
                Add(Environment.GetEnvironmentVariable("OneDriveConsumer"));
                Add(Environment.GetEnvironmentVariable("OneDriveCommercial"));
            }
            foreach (string e in Settings.Data.ExtraRoots) Add(e);
            return Minimize(r);
        }

        /// <summary>Drops duplicates and folders that lie inside another listed folder.</summary>
        static List<string> Minimize(List<string> roots)
        {
            var keep = new List<string>();
            foreach (string p in roots.Distinct(StringComparer.OrdinalIgnoreCase).OrderBy(p => p.Length))
            {
                string withSep = p.EndsWith("\\") ? p : p + "\\";
                if (!keep.Any(k => withSep.StartsWith(k.EndsWith("\\") ? k : k + "\\", StringComparison.OrdinalIgnoreCase)))
                    keep.Add(p);
            }
            return keep;
        }
    }
}
