using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Windows;

namespace DocumentSlider
{
    public partial class App : Application
    {
        void OnStartup(object sender, StartupEventArgs e)
        {
            DispatcherUnhandledException += (s, ex) =>
            {
                MessageBox.Show(ex.Exception.Message, "Document Slider", MessageBoxButton.OK, MessageBoxImage.Warning);
                ex.Handled = true;
            };

            string[] args = e.Args.Where(a => !a.StartsWith("--", StringComparison.Ordinal)).ToArray();
            if (args.Length > 0 && TryOpenWith(args)) return;

            var main = new MainWindow();
            main.Show();
            // command-line shortcuts:  --picker   --albums   --album=NAME
            foreach (string a in e.Args)
            {
                if (a == "--picker") main.OpenFilePicker();
                else if (a == "--albums") main.OpenAlbumList();
                else if (a.StartsWith("--album=", StringComparison.Ordinal))
                {
                    var al = AlbumStore.Instance.Albums.FirstOrDefault(x => string.Equals(x.Name, a.Substring(8), StringComparison.OrdinalIgnoreCase));
                    if (al != null) main.OpenAlbum(al);
                }
            }
        }

        /// <summary>"Open with": a folder opens the grid, file(s) open straight in the viewer (a single file swipes through its folder).</summary>
        static bool TryOpenWith(string[] args)
        {
            string first = args[0];
            if (Directory.Exists(first))
            {
                var mw = new MainWindow();
                mw.Show();
                mw.OpenFolder(first);
                return true;
            }

            var files = args.Where(File.Exists).Where(f => MediaItem.IsSupported(Path.GetFileName(f))).ToList();
            if (files.Count == 0) return false;

            List<MediaItem> list;
            int start = 0;
            if (files.Count == 1)
            {
                string dir = Path.GetDirectoryName(Path.GetFullPath(files[0]));
                list = MediaScanner.Scan(new[] { dir }, false, default);
                list.Sort(MediaItem.ByName);
                var me = MediaItem.FromPath(Path.GetFullPath(files[0]));
                start = list.IndexOf(me);
                if (start < 0) { list.Add(me); list.Sort(MediaItem.ByName); start = list.IndexOf(me); }
            }
            else
            {
                list = files.Select(f => MediaItem.FromPath(Path.GetFullPath(f))).ToList();
                list.Sort(MediaItem.ByName);
            }
            new ViewerWindow(list, start).Show();
            return true;
        }
    }
}
