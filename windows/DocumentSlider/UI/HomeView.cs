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
            var col = new StackPanel { Margin = new Thickness(32, 28, 32, 28), MaxWidth = 760, HorizontalAlignment = HorizontalAlignment.Center };

            col.Children.Add(new TextBlock
            {
                Text = "Document Slider",
                FontSize = 32,
                FontWeight = FontWeights.Bold,
                Foreground = Theme.PrimaryDark
            });
            col.Children.Add(new TextBlock
            {
                Text = "Lihat gambar, PDF, dan dokumen Word; geser kiri-kanan antar file; dan susun album sendiri.",
                Foreground = Brushes.DimGray,
                FontSize = 14,
                Margin = new Thickness(0, 4, 0, 22),
                TextWrapping = TextWrapping.Wrap
            });

            col.Children.Add(Card("Buka Folder", "Tampilkan seluruh isi satu folder sebagai thumbnail (urut nama).", main.PickAndOpenFolder));
            col.Children.Add(Card("Buka File", "Cari & pilih satu atau beberapa gambar / PDF / dokumen Word (bisa dipersempit per folder dan jenis file).",
                main.OpenFilePicker));
            col.Children.Add(Card("Album", "Kumpulkan gambar, PDF & dokumen dari berbagai folder, atur urutannya sendiri.", main.OpenAlbumList));

            col.Children.Add(new TextBlock
            {
                Text = "Folder terakhir",
                FontSize = 15,
                FontWeight = FontWeights.SemiBold,
                Foreground = Theme.Primary,
                Margin = new Thickness(2, 14, 0, 6)
            });
            col.Children.Add(recentPanel);

            col.Children.Add(new TextBlock
            {
                Text = "Tips: di viewer gunakan ← → untuk pindah file, F11 layar penuh, Esc keluar, roda mouse untuk zoom / gulir, "
                       + "dua kali klik untuk memperbesar. Bisa juga dibuka dari Explorer: klik kanan file → Buka dengan → DocumentSlider.exe.",
                Foreground = Brushes.Gray,
                FontSize = 12,
                Margin = new Thickness(2, 24, 0, 0),
                TextWrapping = TextWrapping.Wrap
            });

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
                var b = new Button
                {
                    Content = dir,
                    Style = Theme.OnLight,
                    HorizontalContentAlignment = HorizontalAlignment.Left,
                    HorizontalAlignment = HorizontalAlignment.Stretch,
                    Padding = new Thickness(8, 5, 8, 5)
                };
                b.Click += (s, e) => main.OpenFolder(dir);
                recentPanel.Children.Add(b);
                if (++n >= 6) break;
            }
            if (n == 0)
                recentPanel.Children.Add(new TextBlock { Text = "(belum ada)", Foreground = Brushes.Gray, Margin = new Thickness(8, 0, 0, 0) });
        }

        static Border Card(string title, string desc, Action click)
        {
            var inner = new StackPanel();
            inner.Children.Add(new TextBlock { Text = title, FontSize = 20, FontWeight = FontWeights.Bold, Foreground = Theme.Primary });
            inner.Children.Add(new TextBlock
            {
                Text = desc,
                FontSize = 14,
                Foreground = Brushes.DimGray,
                Margin = new Thickness(0, 4, 0, 0),
                TextWrapping = TextWrapping.Wrap
            });
            var b = new Border
            {
                Background = Brushes.White,
                CornerRadius = new CornerRadius(8),
                Padding = new Thickness(20),
                Margin = new Thickness(0, 0, 0, 14),
                Cursor = Cursors.Hand,
                BorderBrush = new SolidColorBrush(Color.FromRgb(0xDD, 0xDD, 0xDD)),
                BorderThickness = new Thickness(1),
                Child = inner,
                Focusable = true
            };
            b.MouseEnter += (s, e) => b.BorderBrush = Theme.Primary;
            b.MouseLeave += (s, e) => b.BorderBrush = new SolidColorBrush(Color.FromRgb(0xDD, 0xDD, 0xDD));
            b.MouseLeftButtonUp += (s, e) => click();
            b.KeyDown += (s, e) => { if (e.Key == Key.Enter || e.Key == Key.Space) click(); };
            return b;
        }
    }
}
