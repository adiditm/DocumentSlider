using System;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace DocumentSlider
{
    /// <summary>Start screen: Buka Folder, Buka File, Album and recently opened folders.</summary>
    public sealed class HomeView : UserControl, IView
    {
        readonly MainWindow main;
        readonly StackPanel recentPanel = new StackPanel();

        public string Title => "";

        public HomeView(MainWindow main)
        {
            this.main = main;
            Background = Theme.Surface;

            var scroll = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
            var col = new StackPanel { Margin = new Thickness(32, 24, 32, 28), MaxWidth = 760, HorizontalAlignment = HorizontalAlignment.Center };

            var hero = new Border
            {
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(24, 20, 24, 20),
                Margin = new Thickness(0, 0, 0, 20),
                Background = new LinearGradientBrush(
                    Color.FromRgb(0x00, 0x79, 0x6B),
                    Color.FromRgb(0x15, 0x5E, 0x75),
                    new Point(0, 0), new Point(1, 1))
            };
            var heroStack = new StackPanel();
            heroStack.Children.Add(new TextBlock
            {
                Text = "Document Slider",
                FontSize = 30,
                FontWeight = FontWeights.Bold,
                Foreground = Brushes.White
            });
            heroStack.Children.Add(new TextBlock
            {
                Text = "Lihat gambar, PDF, dan dokumen Word; beri anotasi pensil; geser kiri-kanan; dan susun album sendiri.",
                Foreground = new SolidColorBrush(Color.FromArgb(0xE6, 0xFF, 0xFF, 0xFF)),
                FontSize = 14,
                Margin = new Thickness(0, 5, 0, 0),
                TextWrapping = TextWrapping.Wrap
            });
            hero.Child = heroStack;
            col.Children.Add(hero);

            col.Children.Add(Card(Icons.Folder, Theme.AmberSoft, Theme.Amber, "Buka Folder",
                "Tampilkan seluruh isi satu folder sebagai thumbnail (urut nama).", main.PickAndOpenFolder));
            col.Children.Add(Card(Icons.FileSearch, Theme.BlueSoft, Theme.Blue, "Buka File",
                "Cari & pilih satu atau beberapa gambar / PDF / dokumen Word (bisa dipersempit per folder dan jenis file).",
                main.OpenFilePicker));
            col.Children.Add(Card(Icons.Album, Theme.PurpleSoft, Theme.Purple, "Album",
                "Kumpulkan gambar, PDF & dokumen dari berbagai folder, atur urutannya sendiri.", main.OpenAlbumList));

            col.Children.Add(Card(Icons.Camera, Theme.PrimarySoft, Theme.Primary, "Foto Dokumen",
                "Pilih foto partitur atau dokumen, potong sisa pinggiran (4 sudut + kaca pembesar), simpan ke Camera Roll & masukkan ke album.",
                () => main.OpenPhotoDocument()));

            var recentHdr = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(2, 12, 0, 8) };
            recentHdr.Children.Add(Icons.Make(Icons.FolderOpen, 16, Theme.Primary));
            recentHdr.Children.Add(new TextBlock
            {
                Text = "Folder terakhir",
                FontSize = 15,
                FontWeight = FontWeights.SemiBold,
                Foreground = Theme.PrimaryDark,
                Margin = new Thickness(7, 0, 0, 0),
                VerticalAlignment = VerticalAlignment.Center
            });
            col.Children.Add(recentHdr);
            col.Children.Add(recentPanel);

            var tipsBox = new Border
            {
                Background = Theme.BlueSoft,
                BorderBrush = new SolidColorBrush(Color.FromRgb(0xC5, 0xDC, 0xFA)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(10),
                Padding = new Thickness(14, 10, 14, 10),
                Margin = new Thickness(0, 20, 0, 0)
            };
            var tipsRow = new DockPanel { LastChildFill = true };
            var tipIcon = Icons.Make(Icons.Info, 18, Theme.Blue);
            tipIcon.Margin = new Thickness(0, 2, 10, 0);
            tipIcon.VerticalAlignment = VerticalAlignment.Top;
            DockPanel.SetDock(tipIcon, Dock.Left);
            tipsRow.Children.Add(tipIcon);
            tipsRow.Children.Add(new TextBlock
            {
                Text = "Tips: di viewer gunakan ← → untuk pindah file, A untuk mode anotasi (Ctrl+Z Undo), P untuk mode PDF, F11 layar penuh, Esc keluar, roda mouse untuk zoom / gulir. "
                       + "Bisa juga dibuka dari Explorer: klik kanan file → Buka dengan → DocumentSlider.exe.",
                Foreground = new SolidColorBrush(Color.FromRgb(0x1E, 0x3A, 0x5F)),
                FontSize = 12.5,
                TextWrapping = TextWrapping.Wrap
            });
            tipsBox.Child = tipsRow;
            col.Children.Add(tipsBox);

            scroll.Content = col;
            Content = scroll;
            OnResume();
        }

        public void OnResume()
        {
            recentPanel.Children.Clear();
            int n = 0;
            foreach (string f in Settings.Data.Recent)
            {
                if (!Directory.Exists(f)) continue;
                string dir = f;
                var b = Theme.IconBtn(Icons.FolderOpen, dir, Theme.BtnSoftNeutral, () => main.OpenFolder(dir), dir, 14);
                b.HorizontalContentAlignment = HorizontalAlignment.Left;
                b.HorizontalAlignment = HorizontalAlignment.Stretch;
                b.Padding = new Thickness(10, 7, 10, 7);
                b.Margin = new Thickness(0, 0, 0, 5);
                recentPanel.Children.Add(b);
                if (++n >= 6) break;
            }
            if (n == 0)
                recentPanel.Children.Add(new TextBlock { Text = "(belum ada)", Foreground = Brushes.Gray, Margin = new Thickness(8, 0, 0, 0) });
        }

        static Border Card(Geometry icon, Brush badgeBg, Brush accentFg, string title, string desc, Action click)
        {
            var row = new DockPanel { LastChildFill = true };
            var badge = Theme.IconBadge(icon, badgeBg, accentFg, 48, 24);
            badge.Margin = new Thickness(0, 0, 16, 0);
            DockPanel.SetDock(badge, Dock.Left);
            row.Children.Add(badge);

            var chev = Icons.Make(Icons.ChevronRight, 20, new SolidColorBrush(Color.FromRgb(0x94, 0xA3, 0xB8)));
            chev.Margin = new Thickness(12, 0, 0, 0);
            DockPanel.SetDock(chev, Dock.Right);
            row.Children.Add(chev);

            var inner = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
            inner.Children.Add(new TextBlock { Text = title, FontSize = 19, FontWeight = FontWeights.Bold, Foreground = accentFg });
            inner.Children.Add(new TextBlock
            {
                Text = desc,
                FontSize = 13.5,
                Foreground = new SolidColorBrush(Color.FromRgb(0x47, 0x55, 0x69)),
                Margin = new Thickness(0, 3, 0, 0),
                TextWrapping = TextWrapping.Wrap
            });
            row.Children.Add(inner);

            var b = new Border
            {
                Background = Brushes.White,
                CornerRadius = new CornerRadius(10),
                Padding = new Thickness(18, 16, 18, 16),
                Margin = new Thickness(0, 0, 0, 12),
                Cursor = Cursors.Hand,
                BorderBrush = Theme.BorderLight,
                BorderThickness = new Thickness(1),
                Child = row,
                Focusable = true
            };
            b.MouseEnter += (s, e) => { b.BorderBrush = accentFg; b.Background = new SolidColorBrush(Color.FromRgb(0xFC, 0xFD, 0xFF)); };
            b.MouseLeave += (s, e) => { b.BorderBrush = Theme.BorderLight; b.Background = Brushes.White; };
            b.MouseLeftButtonUp += (s, e) => click();
            b.KeyDown += (s, e) => { if (e.Key == Key.Enter || e.Key == Key.Space) click(); };
            return b;
        }
    }
}
