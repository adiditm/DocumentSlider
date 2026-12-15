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

            var bar = new WrapPanel { Margin = new Thickness(8, 6, 8, 6), Background = Brushes.White };
            var bg = new Border { Background = Brushes.White, Child = bar, BorderBrush = Theme.BorderLight, BorderThickness = new Thickness(0, 0, 0, 1) };
            bar.Children.Add(Theme.IconBtn(Icons.Add, "Album baru", Theme.BtnPrimary, NewAlbum));
            openBtn = Theme.IconBtn(Icons.FolderOpen, "Buka", Theme.BtnSoftBlue, OpenSelected);
            renameBtn = Theme.IconBtn(Icons.Edit, "Ganti nama…", Theme.BtnSoftAmber, Rename);
            deleteBtn = Theme.IconBtn(Icons.Delete, "Hapus album", Theme.BtnSoftDanger, Delete);
            bar.Children.Add(openBtn);
            bar.Children.Add(renameBtn);
            bar.Children.Add(deleteBtn);
            DockPanel.SetDock(bg, Dock.Top);
            root.Children.Add(bg);

            string albumPathData = "M4,6H2V20A2,2 0 0,0 4,22H18V20H4V6M20,2H8A2,2 0 0,0 6,4V16A2,2 0 0,0 8,18H20A2,2 0 0,0 22,16V4A2,2 0 0,0 20,2M19,11.5L16.5,8.5L14,11.5L12.25,9.5L9.5,13H19.5L19,11.5Z";
            list.ItemTemplate = (DataTemplate)System.Windows.Markup.XamlReader.Parse(
                "<DataTemplate xmlns=\"http://schemas.microsoft.com/winfx/2006/xaml/presentation\">" +
                "<Border Background=\"White\" BorderBrush=\"#D9E2EC\" BorderThickness=\"1\" CornerRadius=\"10\" Padding=\"14,12\" Margin=\"10,8,10,0\">" +
                "<DockPanel LastChildFill=\"True\">" +
                "<Border DockPanel.Dock=\"Left\" Width=\"42\" Height=\"42\" CornerRadius=\"10\" Background=\"#F3E8FF\" Margin=\"0,0,14,0\">" +
                "<Path Data=\"" + albumPathData + "\" Width=\"20\" Height=\"20\" Stretch=\"Uniform\" Fill=\"#7C3AED\" HorizontalAlignment=\"Center\" VerticalAlignment=\"Center\"/></Border>" +
                "<Border DockPanel.Dock=\"Right\" Background=\"#E0F2F1\" CornerRadius=\"10\" Padding=\"10,4\" VerticalAlignment=\"Center\">" +
                "<TextBlock Text=\"{Binding Sub}\" Foreground=\"#00695C\" FontSize=\"12\" FontWeight=\"SemiBold\"/></Border>" +
                "<TextBlock Text=\"{Binding Text}\" FontSize=\"17\" FontWeight=\"SemiBold\" Foreground=\"#1E293B\" VerticalAlignment=\"Center\"/>" +
                "</DockPanel></Border></DataTemplate>");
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
                Text = "Belum ada album.\nKlik \"Album baru\" untuk membuat album pertama.",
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
