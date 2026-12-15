using System.Collections.Generic;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace DocumentSlider
{
    /// <summary>List of albums: create, rename, delete, open.</summary>
    public sealed class AlbumListView : UserControl, IView
    {
        sealed class Row
        {
            public Album Album;
            public string Text => Album.Name;
            public string Sub => Album.Items.Count + " item";
        }

        readonly MainWindow main;
        readonly ListBox list = new ListBox { BorderThickness = new Thickness(0), Background = Theme.Surface, HorizontalContentAlignment = HorizontalAlignment.Stretch };
        readonly TextBlock empty;
        Button renameBtn, deleteBtn, openBtn;

        public string Title => "Album";

        public AlbumListView(MainWindow main)
        {
            this.main = main;
            var root = new DockPanel();

            var bar = new WrapPanel { Margin = new Thickness(6), Background = Brushes.White };
            var bg = new Border { Background = Brushes.White, Child = bar, BorderBrush = new SolidColorBrush(Color.FromRgb(0xDD, 0xDD, 0xDD)), BorderThickness = new Thickness(0, 0, 0, 1) };
            bar.Children.Add(Theme.Btn("＋ Album baru", Theme.OnLight, NewAlbum));
            openBtn = Theme.Btn("Buka", Theme.OnLight, OpenSelected);
            renameBtn = Theme.Btn("Ganti nama…", Theme.OnLight, Rename);
            deleteBtn = Theme.Btn("Hapus album", Theme.OnLight, Delete);
            bar.Children.Add(openBtn);
            bar.Children.Add(renameBtn);
            bar.Children.Add(deleteBtn);
            DockPanel.SetDock(bg, Dock.Top);
            root.Children.Add(bg);

            list.ItemTemplate = (DataTemplate)System.Windows.Markup.XamlReader.Parse(
                "<DataTemplate xmlns=\"http://schemas.microsoft.com/winfx/2006/xaml/presentation\">" +
                "<Border Background=\"White\" CornerRadius=\"6\" Padding=\"16,12\" Margin=\"10,6,10,0\">" +
                "<StackPanel><TextBlock Text=\"{Binding Text}\" FontSize=\"18\" FontWeight=\"SemiBold\" Foreground=\"#00695C\"/>" +
                "<TextBlock Text=\"{Binding Sub}\" Foreground=\"DimGray\" Margin=\"0,2,0,0\"/></StackPanel></Border></DataTemplate>");
            list.SelectionChanged += (s, e) => UpdateButtons();
            list.MouseDoubleClick += (s, e) => { if (Theme.FindAncestor<ListBoxItem>(e.OriginalSource as DependencyObject) != null) OpenSelected(); };
            list.KeyDown += (s, e) =>
            {
                if (e.Key == Key.Enter) OpenSelected();
                else if (e.Key == Key.Delete) Delete();
            };

            var grid = new Grid();
            grid.Children.Add(list);
            empty = new TextBlock
            {
                Text = "Belum ada album.\nKlik \"＋ Album baru\" untuk membuat album pertama.",
                Foreground = Brushes.Gray,
                FontSize = 15,
                TextAlignment = TextAlignment.Center,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
                IsHitTestVisible = false
            };
            grid.Children.Add(empty);
            root.Children.Add(grid);
            Content = root;
            OnResume();
        }

        public void OnResume()
        {
            Album sel = (list.SelectedItem as Row)?.Album;
            var rows = AlbumStore.Instance.Albums.Select(a => new Row { Album = a }).ToList();
            list.ItemsSource = rows;
            if (sel != null) list.SelectedItem = rows.FirstOrDefault(r => r.Album == sel);
            empty.Visibility = rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
            UpdateButtons();
        }

        void UpdateButtons()
        {
            bool has = list.SelectedItem != null;
            openBtn.IsEnabled = renameBtn.IsEnabled = deleteBtn.IsEnabled = has;
        }

        void NewAlbum()
        {
            string name = Prompt.Ask(main, "Album baru", "Nama album:");
            if (string.IsNullOrWhiteSpace(name)) return;
            AlbumStore.Instance.Create(name.Trim());
            OnResume();
        }

        void Rename()
        {
            if (!(list.SelectedItem is Row r)) return;
            string name = Prompt.Ask(main, "Ganti nama album", "Nama album:", r.Album.Name);
            if (string.IsNullOrWhiteSpace(name)) return;
            AlbumStore.Instance.Rename(r.Album, name.Trim());
            OnResume();
        }

        void Delete()
        {
            if (!(list.SelectedItem is Row r)) return;
            if (MessageBox.Show(main, "Hapus album \"" + r.Album.Name + "\"?\nFile aslinya tidak ikut terhapus.", "Hapus album",
                    MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes) return;
            AlbumStore.Instance.Delete(r.Album);
            OnResume();
        }

        void OpenSelected()
        {
            if (!(list.SelectedItem is Row r)) return;
            main.OpenAlbum(r.Album);
        }
    }
}
