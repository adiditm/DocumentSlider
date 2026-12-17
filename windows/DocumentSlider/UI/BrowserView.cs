using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Threading;

namespace DocumentSlider
{
    public enum BrowserMode
    {
        Folder,         // thumbnails of one folder (by name)
        Album,          // an album, in manual order
        PickForAlbum,   // gallery-style search, add selection to an album
        PickForOpen     // gallery-style search, open the selection in the viewer
    }

    /// <summary>One thumbnail cell.</summary>
    public sealed class GridItem : INotifyPropertyChanged
    {
        public MediaItem Item { get; }
        public bool ThumbRequested;
        ImageSource thumb;
        int order;

        public GridItem(MediaItem item, int order)
        {
            Item = item;
            this.order = order;
        }

        public string Name => Item.Name;
        public ImageSource Thumb
        {
            get => thumb;
            set { thumb = value; Raise(nameof(Thumb)); }
        }
        public string Badge => Item.Kind == Kinds.Pdf ? "PDF" : Item.Kind == Kinds.Doc ? (Item.Extension == ".docx" ? "DOCX" : "DOC") : "";
        public Visibility BadgeVis => Badge.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        public Brush BadgeBrush => Item.Kind == Kinds.Pdf ? Theme.PdfRed : Theme.DocBlue;
        public string OrderText => order > 0 ? order.ToString() : "";
        public Visibility OrderVis => order > 0 ? Visibility.Visible : Visibility.Collapsed;
        public Visibility MissingVis => Item.Exists ? Visibility.Collapsed : Visibility.Visible;
        public string Tip => Item.Path;

        public event PropertyChangedEventHandler PropertyChanged;
        void Raise(string n) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(n));
    }

    /// <summary>
    /// Thumbnail browser used for: a folder, an album (manual order, drag to reorder) and the gallery-style pickers.
    /// </summary>
    public sealed class BrowserView : UserControl, IView
    {
        const int Cell = 172;
        const string Ns = "xmlns=\"http://schemas.microsoft.com/winfx/2006/xaml/presentation\" xmlns:x=\"http://schemas.microsoft.com/winfx/2006/xaml\"";

        sealed class FolderEntry
        {
            public string Key { get; set; }
            public string Label { get; set; }
        }

        readonly MainWindow main;
        readonly BrowserMode mode;
        readonly Album album;

        ListBox list;
        FilterBar filter;
        ComboBox folderCombo;
        TextBlock status, empty, scopeLabel;
        Button actionBtn, scopeClear, sortBtn;
        CheckBox subCheck;
        ProgressBar busy;
        readonly List<Button> selectionButtons = new List<Button>();
        readonly DispatcherTimer thumbTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(60) };

        List<MediaItem> all = new List<MediaItem>();
        List<GridItem> shown = new List<GridItem>();
        CancellationTokenSource cts;
        string folderDir, scopeDir, baseTitle = "";
        bool sortDesc, suppressCombo;
        Point dragStart;
        GridItem dragItem;

        public string Title { get; private set; } = "";

        bool IsPick => mode == BrowserMode.PickForAlbum || mode == BrowserMode.PickForOpen;

        public BrowserView(MainWindow main, BrowserMode mode, Album album)
        {
            this.main = main;
            this.mode = mode;
            this.album = album;
            Build();
            thumbTimer.Tick += (s, e) => { thumbTimer.Stop(); RequestVisibleThumbs(); };
            Unloaded += (s, e) => { thumbTimer.Stop(); };
        }

        // ------------------------------------------------------------------ UI

        void Build()
        {
            var root = new DockPanel { Background = Theme.Surface };

            // ---- toolbars
            var tools = new StackPanel { Background = Brushes.White };
            var row1 = new WrapPanel { Margin = new Thickness(6, 4, 6, 2) };
            tools.Children.Add(row1);

            filter = new FilterBar();
            filter.Changed += ApplyFilter;

            switch (mode)
            {
                case BrowserMode.Folder:
                    sortBtn = Theme.IconBtn(Icons.Sort, "Urutan: A → Z", Theme.BtnSoftBlue, () =>
                    {
                        sortDesc = !sortDesc;
                        Theme.SetIconBtn(sortBtn, Icons.Sort, sortDesc ? "Urutan: Z → A" : "Urutan: A → Z");
                        ApplyFilter();
                    }, "Ubah urutan nama");
                    row1.Children.Add(sortBtn);
                    subCheck = new CheckBox { Content = "Sertakan subfolder", Margin = new Thickness(10, 0, 10, 0), VerticalAlignment = VerticalAlignment.Center };
                    subCheck.Click += async (s, e) => await LoadFolderCore();
                    row1.Children.Add(subCheck);
                    row1.Children.Add(Theme.IconBtn(Icons.FolderOpen, "Buka folder lain…", Theme.BtnSoftAmber, () => main.PickAndOpenFolder()));
                    row1.Children.Add(Theme.IconBtn(Icons.External, "Tampilkan di Explorer", Theme.BtnSoftNeutral, () =>
                    {
                        if (folderDir != null) Process.Start(new ProcessStartInfo("explorer.exe", "\"" + folderDir + "\"") { UseShellExecute = true });
                    }));
                    row1.Children.Add(filter);
                    break;

                case BrowserMode.Album:
                    row1.Children.Add(Theme.IconBtn(Icons.Add, "Tambah media", Theme.BtnPrimary, AddMedia, "Cari gambar / PDF / dokumen dan masukkan ke album"));
                    row1.Children.Add(Theme.IconBtn(Icons.Camera, "Foto dokumen", Theme.BtnSoftTeal, () => main.OpenPhotoDocument(album), "Pilih foto, potong area dokumen, lalu masukkan ke album ini"));
                    row1.Children.Add(Theme.IconBtn(Icons.Play, "Buka dari awal", Theme.BtnSuccess, () => OpenFrom(0)));
                    var row2 = new WrapPanel { Margin = new Thickness(6, 2, 6, 4) };
                    row2.Children.Add(new TextBlock
                    {
                        Text = "Urutan:  seret thumbnail, atau pilih lalu pakai tombol →",
                        VerticalAlignment = VerticalAlignment.Center,
                        Foreground = Brushes.Gray,
                        Margin = new Thickness(6, 0, 8, 0)
                    });
                    row2.Children.Add(SelBtn(Icons.First, "Awal", Theme.BtnSoftAmber, () => MoveSelection(i => 0)));
                    row2.Children.Add(SelBtn(Icons.Prev, "Maju", Theme.BtnSoftNeutral, () => MoveSelection(i => i - 1), "Geser satu posisi ke depan"));
                    row2.Children.Add(SelBtn(Icons.Next, "Mundur", Theme.BtnSoftNeutral, () => MoveSelection(i => i + 1), "Geser satu posisi ke belakang"));
                    row2.Children.Add(SelBtn(Icons.Last, "Akhir", Theme.BtnSoftAmber, () => MoveSelection(i => int.MaxValue)));
                    row2.Children.Add(SelBtn(Icons.Number, "Ke nomor…", Theme.BtnSoftBlue, MoveToNumber));
                    row2.Children.Add(SelBtn(Icons.Delete, "Keluarkan dari album", Theme.BtnSoftDanger, RemoveSelected, "File asli tidak dihapus (Delete)"));
                    tools.Children.Add(row2);
                    break;

                default: // pickers
                    var scopeRow = new DockPanel { Margin = new Thickness(6, 3, 6, 3) };
                    var pick = Theme.IconBtn(Icons.FolderOpen, "Pilih folder…", Theme.BtnSoftAmber, ChooseScope, "Persempit pencarian ke satu folder (termasuk subfolder)");
                    DockPanel.SetDock(pick, Dock.Left);
                    scopeRow.Children.Add(pick);
                    Button more = null;
                    more = Theme.IconBtn(Icons.More, "Opsi", Theme.BtnSoftNeutral, () => ShowMoreMenu(more), "Lokasi pencarian & pindai ulang");
                    DockPanel.SetDock(more, Dock.Right);
                    scopeRow.Children.Add(more);
                    scopeClear = Theme.IconBtn(Icons.Close, "Semua folder", Theme.BtnSoftNeutral, () => SetScope(null));
                    DockPanel.SetDock(scopeClear, Dock.Right);
                    scopeRow.Children.Add(scopeClear);
                    scopeLabel = new TextBlock
                    {
                        VerticalAlignment = VerticalAlignment.Center,
                        Margin = new Thickness(8, 0, 8, 0),
                        Foreground = Brushes.DimGray,
                        TextTrimming = TextTrimming.CharacterEllipsis
                    };
                    scopeRow.Children.Add(scopeLabel);
                    tools.Children.Add(scopeRow);

                    var row2p = new DockPanel { Margin = new Thickness(6, 0, 6, 4) };
                    var selAll = Theme.IconBtn(Icons.SelectAll, "Pilih semua yang tampil", Theme.BtnSoftBlue, () => { list.SelectAll(); });
                    var clear = Theme.IconBtn(Icons.Deselect, "Kosongkan pilihan", Theme.BtnSoftDanger, () => { list.UnselectAll(); });
                    DockPanel.SetDock(clear, Dock.Right);
                    DockPanel.SetDock(selAll, Dock.Right);
                    row2p.Children.Add(clear);
                    row2p.Children.Add(selAll);
                    folderCombo = new ComboBox
                    {
                        DisplayMemberPath = "Label",
                        SelectedValuePath = "Key",
                        MinWidth = 260,
                        MaxWidth = 460,
                        Margin = new Thickness(2, 0, 10, 0),
                        VerticalContentAlignment = VerticalAlignment.Center,
                        HorizontalAlignment = HorizontalAlignment.Left
                    };
                    folderCombo.SelectionChanged += (s, e) => { if (!suppressCombo) ApplyFilter(); };
                    DockPanel.SetDock(folderCombo, Dock.Left);
                    row2p.Children.Add(folderCombo);
                    row2p.Children.Add(filter);
                    tools.Children.Add(row2p);
                    UpdateScopeRow();
                    break;
            }

            tools.Children.Add(new Border { Height = 1, Background = Theme.BorderLight });
            DockPanel.SetDock(tools, Dock.Top);
            root.Children.Add(tools);

            // ---- bottom bar (status, pick action)
            var bottom = new DockPanel { Background = Brushes.White, LastChildFill = true };
            var bline = new Border { Height = 1, Background = Theme.BorderLight };
            DockPanel.SetDock(bline, Dock.Top);
            bottom.Children.Add(bline);
            status = new TextBlock { Margin = new Thickness(12, 6, 12, 6), VerticalAlignment = VerticalAlignment.Center, Foreground = Brushes.DimGray };
            if (IsPick)
            {
                actionBtn = Theme.IconBtn(Icons.FileSearch, "Pilih gambar / PDF / dokumen",
                    mode == BrowserMode.PickForOpen ? Theme.BtnSuccess : Theme.BtnPrimary, CommitPick);
                actionBtn.Padding = new Thickness(16, 7, 16, 7);
                actionBtn.Margin = new Thickness(6);
                DockPanel.SetDock(actionBtn, Dock.Right);
                bottom.Children.Add(actionBtn);
            }
            bottom.Children.Add(status);
            DockPanel.SetDock(bottom, Dock.Bottom);
            root.Children.Add(bottom);

            // ---- the grid
            var grid = new Grid();
            list = new ListBox
            {
                BorderThickness = new Thickness(0),
                Background = Theme.Surface,
                SelectionMode = IsPick ? SelectionMode.Multiple : SelectionMode.Extended,
                ItemTemplate = (DataTemplate)XamlReader.Parse(
                    "<DataTemplate " + Ns + ">" +
                    "<Grid Width=\"" + Cell + "\" Height=\"" + Cell + "\" Background=\"#D5D8DC\" ToolTip=\"{Binding Tip}\">" +
                    "<Image Source=\"{Binding Thumb}\" Stretch=\"UniformToFill\" RenderOptions.BitmapScalingMode=\"HighQuality\"/>" +
                    "<TextBlock Text=\"File tidak ditemukan\" Visibility=\"{Binding MissingVis}\" HorizontalAlignment=\"Center\" VerticalAlignment=\"Center\" Foreground=\"#555\"/>" +
                    "<Border VerticalAlignment=\"Bottom\" Background=\"#99000000\" Padding=\"6,3\"><TextBlock Text=\"{Binding Name}\" Foreground=\"White\" FontSize=\"12\" TextTrimming=\"CharacterEllipsis\"/></Border>" +
                    "<Border HorizontalAlignment=\"Left\" VerticalAlignment=\"Top\" Margin=\"5\" Background=\"{Binding BadgeBrush}\" CornerRadius=\"3\" Padding=\"6,1\" Visibility=\"{Binding BadgeVis}\">" +
                    "<TextBlock Text=\"{Binding Badge}\" Foreground=\"White\" FontSize=\"11\" FontWeight=\"Bold\"/></Border>" +
                    "<Border HorizontalAlignment=\"Right\" VerticalAlignment=\"Top\" Margin=\"5\" Background=\"#E6004D40\" CornerRadius=\"11\" MinWidth=\"22\" Height=\"22\" Padding=\"6,0\" Visibility=\"{Binding OrderVis}\">" +
                    "<TextBlock Text=\"{Binding OrderText}\" Foreground=\"White\" FontSize=\"12\" FontWeight=\"Bold\" VerticalAlignment=\"Center\" HorizontalAlignment=\"Center\"/></Border>" +
                    "</Grid></DataTemplate>"),
                ItemsPanel = (ItemsPanelTemplate)XamlReader.Parse("<ItemsPanelTemplate " + Ns + "><WrapPanel/></ItemsPanelTemplate>"),
                ItemContainerStyle = (Style)XamlReader.Parse(
                    "<Style " + Ns + " TargetType=\"ListBoxItem\">" +
                    "<Setter Property=\"Padding\" Value=\"0\"/><Setter Property=\"Margin\" Value=\"3\"/>" +
                    "<Setter Property=\"Template\"><Setter.Value><ControlTemplate TargetType=\"ListBoxItem\">" +
                    "<Grid x:Name=\"root\" Background=\"Transparent\"><ContentPresenter/>" +
                    "<Border x:Name=\"hover\" Background=\"#18000000\" Visibility=\"Collapsed\" IsHitTestVisible=\"False\"/>" +
                    "<Border x:Name=\"sel\" BorderBrush=\"#FFB300\" BorderThickness=\"4\" Visibility=\"Collapsed\" IsHitTestVisible=\"False\"/>" +
                    "<Border x:Name=\"tick\" HorizontalAlignment=\"Right\" VerticalAlignment=\"Bottom\" Margin=\"0,0,6,26\" Width=\"24\" Height=\"24\" CornerRadius=\"12\" Background=\"#FFB300\" Visibility=\"Collapsed\" IsHitTestVisible=\"False\">" +
                    "<TextBlock Text=\"✓\" Foreground=\"Black\" FontWeight=\"Bold\" HorizontalAlignment=\"Center\" VerticalAlignment=\"Center\"/></Border></Grid>" +
                    "<ControlTemplate.Triggers>" +
                    "<Trigger Property=\"IsMouseOver\" Value=\"True\"><Setter TargetName=\"hover\" Property=\"Visibility\" Value=\"Visible\"/></Trigger>" +
                    "<Trigger Property=\"IsSelected\" Value=\"True\"><Setter TargetName=\"sel\" Property=\"Visibility\" Value=\"Visible\"/><Setter TargetName=\"tick\" Property=\"Visibility\" Value=\"Visible\"/></Trigger>" +
                    "</ControlTemplate.Triggers></ControlTemplate></Setter.Value></Setter></Style>"),
                AllowDrop = mode == BrowserMode.Album
            };
            ScrollViewer.SetHorizontalScrollBarVisibility(list, ScrollBarVisibility.Disabled);
            ScrollViewer.SetCanContentScroll(list, false);
            list.AddHandler(ScrollViewer.ScrollChangedEvent, new ScrollChangedEventHandler((s, e) => ScheduleThumbs()));
            list.SizeChanged += (s, e) => ScheduleThumbs();
            list.SelectionChanged += (s, e) => OnSelectionChanged();
            list.MouseDoubleClick += (s, e) =>
            {
                var c = Theme.FindAncestor<ListBoxItem>(e.OriginalSource as DependencyObject);
                if (c?.DataContext is GridItem g) OpenItem(g);
            };
            list.KeyDown += OnListKeyDown;
            list.PreviewMouseRightButtonDown += (s, e) =>
            {
                var c = Theme.FindAncestor<ListBoxItem>(e.OriginalSource as DependencyObject);
                if (c != null && !c.IsSelected)
                {
                    list.SelectedItems.Clear();
                    c.IsSelected = true;
                }
            };
            list.ContextMenuOpening += (s, e) =>
            {
                var menu = BuildContextMenu();
                if (menu == null) e.Handled = true;
                else list.ContextMenu = menu;
            };
            if (mode == BrowserMode.Album)
            {
                list.PreviewMouseLeftButtonDown += (s, e) =>
                {
                    dragStart = e.GetPosition(null);
                    dragItem = Theme.FindAncestor<ListBoxItem>(e.OriginalSource as DependencyObject)?.DataContext as GridItem;
                };
                list.PreviewMouseMove += OnDragMove;
                list.DragOver += OnDragOver;
                list.Drop += OnDrop;
            }
            grid.Children.Add(list);

            empty = new TextBlock
            {
                FontSize = 15,
                Foreground = Brushes.Gray,
                TextAlignment = TextAlignment.Center,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
                Visibility = Visibility.Collapsed,
                IsHitTestVisible = false
            };
            grid.Children.Add(empty);
            busy = new ProgressBar { IsIndeterminate = true, Height = 4, VerticalAlignment = VerticalAlignment.Top, Visibility = Visibility.Collapsed };
            grid.Children.Add(busy);
            root.Children.Add(grid);
            Content = root;
            OnSelectionChanged();
        }

        Button SelBtn(Geometry icon, string text, Style style, Action click, string tip = null)
        {
            var b = Theme.IconBtn(icon, text, style, click, tip);
            selectionButtons.Add(b);
            return b;
        }

        // ------------------------------------------------------------------ loading

        void Cancel()
        {
            cts?.Cancel();
            cts = null;
        }

        void SetBusy(bool on, string text = null)
        {
            busy.Visibility = on ? Visibility.Visible : Visibility.Collapsed;
            if (text != null) status.Text = text;
        }

        public async void LoadFolder(string dir)
        {
            folderDir = dir;
            baseTitle = Path.GetFileName(dir.TrimEnd('\\', '/'));
            if (string.IsNullOrEmpty(baseTitle)) baseTitle = dir;
            Title = baseTitle;
            main.RefreshTitle();
            await LoadFolderCore();
        }

        async Task LoadFolderCore()
        {
            Cancel();
            var my = cts = new CancellationTokenSource();
            bool sub = subCheck?.IsChecked == true;
            string dir = folderDir;
            SetBusy(true, "Membaca folder…");
            try
            {
                var items = await Task.Run(() => MediaScanner.Scan(new[] { dir }, sub, my.Token));
                if (my.IsCancellationRequested) return;
                all = items;
                ApplyFilter();
            }
            catch (OperationCanceledException) { }
            catch (Exception ex) { status.Text = "Gagal membaca folder: " + ex.Message; }
            finally { if (cts == my) SetBusy(false); }
        }

        public void LoadAlbum()
        {
            baseTitle = album.Name;
            Title = baseTitle;
            main.RefreshTitle();
            all = AlbumStore.Instance.Resolve(album);
            ApplyFilter();
        }

        public async void StartPick()
        {
            baseTitle = mode == BrowserMode.PickForOpen ? "Buka File" : "Tambah ke \"" + album.Name + "\"";
            Title = baseTitle;
            main.RefreshTitle();
            await ScanPick(false, false);
        }

        async Task ScanPick(bool allDrives, bool force)
        {
            Cancel();
            var my = cts = new CancellationTokenSource();
            var roots = scopeDir != null ? new List<string> { scopeDir } : MediaScanner.DefaultRoots(allDrives);
            var progress = new Progress<int>(n => { if (cts == my) status.Text = "Memindai… " + n + " file ditemukan"; });
            SetBusy(true, "Memindai…");
            try
            {
                var items = await Task.Run(() => MediaScanner.ScanCached(roots, true, force || allDrives, my.Token, progress));
                if (my.IsCancellationRequested) return;
                all = items;
                BuildFolderCombo();
                ApplyFilter();
            }
            catch (OperationCanceledException) { }
            catch (Exception ex) { status.Text = "Gagal memindai: " + ex.Message; }
            finally { if (cts == my) SetBusy(false); }
        }

        void BuildFolderCombo()
        {
            var groups = all.GroupBy(m => m.Folder, StringComparer.OrdinalIgnoreCase).OrderBy(g => g.Key, StringComparer.OrdinalIgnoreCase).ToList();
            var entries = new List<FolderEntry>
            {
                new FolderEntry { Key = "", Label = (scopeDir == null ? "Semua folder" : "Folder ini + subfolder") + "  (" + all.Count + ")" }
            };
            foreach (var g in groups)
            {
                string parent = Path.GetFileName(Path.GetDirectoryName(g.Key) ?? "");
                string name = Path.GetFileName(g.Key);
                if (string.IsNullOrEmpty(name)) name = g.Key;
                entries.Add(new FolderEntry { Key = g.Key, Label = (string.IsNullOrEmpty(parent) ? "" : parent + "\\") + name + "  (" + g.Count() + ")" });
            }
            suppressCombo = true;
            folderCombo.ItemsSource = entries;
            folderCombo.SelectedIndex = 0;
            suppressCombo = false;
        }

        void ChooseScope()
        {
            var dlg = new Microsoft.Win32.OpenFolderDialog { Title = "Pilih folder pencarian (subfolder ikut dicari)" };
            if (scopeDir != null && Directory.Exists(scopeDir)) dlg.InitialDirectory = scopeDir;
            else if (!string.IsNullOrEmpty(Settings.Data.LastFolder) && Directory.Exists(Settings.Data.LastFolder)) dlg.InitialDirectory = Settings.Data.LastFolder;
            if (dlg.ShowDialog(main) == true)
            {
                Settings.Data.LastFolder = dlg.FolderName;
                Settings.Save();
                SetScope(dlg.FolderName);
            }
        }

        async void SetScope(string dir)
        {
            scopeDir = dir;
            UpdateScopeRow();
            await ScanPick(false, false);
        }

        void UpdateScopeRow()
        {
            if (scopeLabel == null) return;
            if (scopeDir == null)
            {
                scopeLabel.Text = "Mencari di semua lokasi (Gambar, Dokumen, Desktop, Unduhan, OneDrive)";
                scopeClear.Visibility = Visibility.Collapsed;
            }
            else
            {
                scopeLabel.Text = "Folder: " + scopeDir + "  (+ subfolder)";
                scopeClear.Visibility = Visibility.Visible;
            }
        }

        void ShowMoreMenu(Button anchor)
        {
            var m = new ContextMenu { PlacementTarget = anchor, Placement = PlacementMode.Bottom };
            var add = new MenuItem { Header = "Tambah lokasi pencarian…", Icon = Icons.Make(Icons.Add, 14, Theme.Primary) };
            add.Click += async (s, e) =>
            {
                var dlg = new Microsoft.Win32.OpenFolderDialog { Title = "Tambah folder ke lokasi pencarian" };
                if (dlg.ShowDialog(main) == true)
                {
                    Settings.Data.ExtraRoots.Add(dlg.FolderName);
                    Settings.Save();
                    await ScanPick(false, true);
                }
            };
            m.Items.Add(add);
            if (Settings.Data.ExtraRoots.Count > 0)
            {
                var reset = new MenuItem { Header = "Hapus semua lokasi tambahan (" + Settings.Data.ExtraRoots.Count + ")", Icon = Icons.Make(Icons.Delete, 14, Theme.Danger) };
                reset.Click += async (s, e) => { Settings.Data.ExtraRoots.Clear(); Settings.Save(); await ScanPick(false, true); };
                m.Items.Add(reset);
            }
            m.Items.Add(new Separator());
            var rescan = new MenuItem { Header = "Pindai ulang", Icon = Icons.Make(Icons.Refresh, 14, Theme.Blue) };
            rescan.Click += async (s, e) => await ScanPick(false, true);
            m.Items.Add(rescan);
            var drives = new MenuItem { Header = "Pindai seluruh drive (lebih lama)", Icon = Icons.Make(Icons.FileSearch, 14, Theme.Amber) };
            drives.Click += async (s, e) => { scopeDir = null; UpdateScopeRow(); await ScanPick(true, true); };
            m.Items.Add(drives);
            m.IsOpen = true;
        }

        // ------------------------------------------------------------------ filtering / display

        void ApplyFilter()
        {
            if (list == null) return;
            IEnumerable<MediaItem> q = all;
            if (mode != BrowserMode.Album)
            {
                int mask = filter.Mask;
                q = q.Where(m => (m.Kind & mask) != 0);
            }
            if (IsPick && folderCombo?.SelectedValue is string key && key.Length > 0)
                q = q.Where(m => string.Equals(m.Folder, key, StringComparison.OrdinalIgnoreCase));
            var l = q.ToList();
            if (mode == BrowserMode.Folder)
            {
                l.Sort(MediaItem.ByName);
                if (sortDesc) l.Reverse();
            }
            else if (IsPick)
            {
                l.Sort(MediaItem.ByFolderThenName);
            }

            int n = 1;
            shown = l.Select(m => new GridItem(m, mode == BrowserMode.Album ? n++ : 0)).ToList();
            list.ItemsSource = shown;
            if (shown.Count > 0) list.ScrollIntoView(shown[0]);

            Title = baseTitle + (mode == BrowserMode.Folder || mode == BrowserMode.Album ? "  (" + shown.Count + ")" : "");
            main.RefreshTitle();

            if (mode == BrowserMode.Album)
                empty.Text = "Album masih kosong.\nKlik \"＋ Tambah media\" untuk mencari gambar / PDF / dokumen.";
            else if (IsPick)
                empty.Text = "Tidak ada file ditemukan.\nCoba ubah filter jenis / folder di atas, atau \"⋯\" → Pindai ulang.";
            else
                empty.Text = "Tidak ada gambar, PDF, atau dokumen di folder ini.\nCoba aktifkan filter jenis file atau \"Sertakan subfolder\".";
            empty.Visibility = shown.Count == 0 && busy.Visibility != Visibility.Visible ? Visibility.Visible : Visibility.Collapsed;
            status.Text = shown.Count + " file" + (all.Count != shown.Count && mode != BrowserMode.Album ? "  (dari " + all.Count + ")" : "");
            OnSelectionChanged();
            ScheduleThumbs();
        }

        void OnSelectionChanged()
        {
            if (list == null) return;
            int n = list.SelectedItems.Count;
            foreach (var b in selectionButtons) b.IsEnabled = n > 0;
            if (actionBtn != null)
            {
                actionBtn.IsEnabled = n > 0;
                if (n == 0)
                {
                    Theme.SetIconBtn(actionBtn, Icons.FileSearch, "Pilih gambar / PDF / dokumen");
                }
                else
                {
                    Theme.SetIconBtn(actionBtn, mode == BrowserMode.PickForOpen ? Icons.Play : Icons.Add,
                        mode == BrowserMode.PickForOpen ? "Buka " + n + " item" : "Tambahkan " + n + " item ke album");
                }
            }
        }

        // ---- lazy thumbnails: only cells near the viewport are decoded

        void ScheduleThumbs()
        {
            thumbTimer.Stop();
            thumbTimer.Start();
        }

        void RequestVisibleThumbs()
        {
            if (list == null || !list.IsLoaded) return;
            double h = list.ActualHeight;
            for (int i = 0; i < shown.Count; i++)
            {
                var g = shown[i];
                if (g.ThumbRequested) continue;
                if (!(list.ItemContainerGenerator.ContainerFromIndex(i) is FrameworkElement c) || !c.IsLoaded) continue;
                Point p;
                try { p = c.TranslatePoint(new Point(0, 0), list); }
                catch { continue; }
                if (p.Y + c.ActualHeight < -500 || p.Y > h + 500) continue;
                g.ThumbRequested = true;
                LoadThumb(g);
            }
        }

        async void LoadThumb(GridItem g)
        {
            try { g.Thumb = await Thumbs.LoadAsync(g.Item); }
            catch { }
        }

        public void OnResume()
        {
            if (mode == BrowserMode.Album) LoadAlbum();
            else ScheduleThumbs();
        }

        // ------------------------------------------------------------------ opening

        IEnumerable<GridItem> Selected() => list.SelectedItems.Cast<GridItem>();

        void OpenItem(GridItem g)
        {
            if (!g.Item.Exists) return;
            if (IsPick)
            {
                new ViewerWindow(new List<MediaItem> { g.Item }, 0) { Owner = main }.Show();
                return;
            }
            var items = shown.Select(x => x.Item).Where(m => m.Exists).ToList();
            int start = items.IndexOf(g.Item);
            if (start >= 0) new ViewerWindow(items, start) { Owner = main }.Show();
        }

        void OpenFrom(int index)
        {
            var items = shown.Select(x => x.Item).Where(m => m.Exists).ToList();
            if (items.Count == 0) return;
            new ViewerWindow(items, Math.Min(index, items.Count - 1)) { Owner = main }.Show();
        }

        void OnListKeyDown(object sender, KeyEventArgs e)
        {
            if (e.Key == Key.Enter && list.SelectedItem is GridItem g) { OpenItem(g); e.Handled = true; }
            else if (e.Key == Key.Delete && mode == BrowserMode.Album) { RemoveSelected(); e.Handled = true; }
        }

        void CommitPick()
        {
            var sel = Selected().Select(g => g.Item).Where(m => m.Exists).ToList();
            if (sel.Count == 0) return;
            if (mode == BrowserMode.PickForAlbum)
            {
                int added = AlbumStore.Instance.Add(album, sel);
                main.ShowToast(added + " item ditambahkan ke \"" + album.Name + "\"");
                main.Back();
            }
            else
            {
                sel.Sort(MediaItem.ByName);
                new ViewerWindow(sel, 0) { Owner = main }.Show();
            }
        }

        // ------------------------------------------------------------------ album editing

        void AddMedia()
        {
            var v = new BrowserView(main, BrowserMode.PickForAlbum, album);
            main.Navigate(v);
            v.StartPick();
        }

        void RemoveSelected()
        {
            var idx = Selected().Select(g => shown.IndexOf(g)).ToList();
            if (idx.Count == 0) return;
            AlbumStore.Instance.Remove(album, idx);
            LoadAlbum();
        }

        /// <summary>Moves the selected items so that the first one lands at <paramref name="target"/>(current first index).</summary>
        void MoveSelection(Func<int, int> target)
        {
            var idx = Selected().Select(g => shown.IndexOf(g)).Where(i => i >= 0).OrderBy(i => i).ToList();
            if (idx.Count == 0) return;
            int k = idx.Count;
            int want = target(idx[0]);
            want = Math.Max(0, Math.Min(want, album.Items.Count - k));
            int first = AlbumStore.Instance.MoveBlock(album, idx, want);
            ReloadAlbum(first, k);
        }

        void MoveToNumber()
        {
            var idx = Selected().Select(g => shown.IndexOf(g)).Where(i => i >= 0).OrderBy(i => i).ToList();
            if (idx.Count == 0) return;
            string s = Prompt.Ask(main, "Pindah ke nomor", "Pindahkan ke nomor urut (1 – " + album.Items.Count + "):", (idx[0] + 1).ToString());
            if (s == null || !int.TryParse(s.Trim(), out int num)) return;
            MoveSelection(i => num - 1);
        }

        void ReloadAlbum(int selectFirst, int selectCount)
        {
            all = AlbumStore.Instance.Resolve(album);
            ApplyFilter();
            list.SelectedItems.Clear();
            for (int i = selectFirst; i < selectFirst + selectCount && i < shown.Count; i++) list.SelectedItems.Add(shown[i]);
            if (selectFirst < shown.Count) list.ScrollIntoView(shown[selectFirst]);
        }

        // ---- drag & drop reordering

        void OnDragMove(object sender, MouseEventArgs e)
        {
            if (e.LeftButton != MouseButtonState.Pressed || dragItem == null) return;
            Vector d = e.GetPosition(null) - dragStart;
            if (Math.Abs(d.X) < SystemParameters.MinimumHorizontalDragDistance && Math.Abs(d.Y) < SystemParameters.MinimumVerticalDragDistance) return;
            var item = dragItem;
            dragItem = null;
            if (!list.SelectedItems.Contains(item))
            {
                list.SelectedItems.Clear();
                list.SelectedItems.Add(item);
            }
            DragDrop.DoDragDrop(list, new DataObject("DocSliderItems", "x"), DragDropEffects.Move);
        }

        void OnDragOver(object sender, DragEventArgs e)
        {
            e.Effects = e.Data.GetDataPresent("DocSliderItems") ? DragDropEffects.Move : DragDropEffects.None;
            e.Handled = true;
            var sv = Theme.FindDescendant<ScrollViewer>(list);
            if (sv == null) return;
            double y = e.GetPosition(list).Y;
            if (y < 50) sv.ScrollToVerticalOffset(sv.VerticalOffset - 24);
            else if (y > list.ActualHeight - 50) sv.ScrollToVerticalOffset(sv.VerticalOffset + 24);
        }

        void OnDrop(object sender, DragEventArgs e)
        {
            if (!e.Data.GetDataPresent("DocSliderItems")) return;
            var idx = Selected().Select(g => shown.IndexOf(g)).Where(i => i >= 0).OrderBy(i => i).ToList();
            if (idx.Count == 0) return;
            var c = Theme.FindAncestor<ListBoxItem>(e.OriginalSource as DependencyObject);
            int k = idx.Count;
            int want;
            if (c?.DataContext is GridItem t)
            {
                int ti = shown.IndexOf(t);
                want = ti > idx[0] ? ti - (k - 1) : ti;
            }
            else want = album.Items.Count - k; // dropped on empty space => to the end
            want = Math.Max(0, Math.Min(want, album.Items.Count - k));
            int first = AlbumStore.Instance.MoveBlock(album, idx, want);
            ReloadAlbum(first, k);
            e.Handled = true;
        }

        // ------------------------------------------------------------------ context menu

        ContextMenu BuildContextMenu()
        {
            var sel = Selected().ToList();
            if (sel.Count == 0) return null;
            var menu = new ContextMenu();

            var open = new MenuItem { Header = "Buka", FontWeight = FontWeights.SemiBold, Icon = Icons.Make(Icons.Play, 14, Theme.Emerald) };
            open.Click += (s, e) => OpenItem(sel[0]);
            menu.Items.Add(open);

            if (mode != BrowserMode.Album)
            {
                var addTo = new MenuItem { Header = "Tambahkan ke album", Icon = Icons.Make(Icons.Album, 14, Theme.Purple) };
                foreach (var a in AlbumStore.Instance.Albums)
                {
                    var target = a;
                    var mi = new MenuItem { Header = a.Name, Icon = Icons.Make(Icons.Folder, 14, Theme.Purple) };
                    mi.Click += (s, e) => AddToAlbum(target, sel.Select(g => g.Item));
                    addTo.Items.Add(mi);
                }
                if (AlbumStore.Instance.Albums.Count > 0) addTo.Items.Add(new Separator());
                var newAlbum = new MenuItem { Header = "Album baru…", Icon = Icons.Make(Icons.Add, 14, Theme.Primary) };
                newAlbum.Click += (s, e) =>
                {
                    string name = Prompt.Ask(main, "Album baru", "Nama album:");
                    if (string.IsNullOrWhiteSpace(name)) return;
                    AddToAlbum(AlbumStore.Instance.Create(name.Trim()), sel.Select(g => g.Item));
                };
                addTo.Items.Add(newAlbum);
                menu.Items.Add(addTo);
            }
            else
            {
                var rem = new MenuItem { Header = "Keluarkan dari album", Icon = Icons.Make(Icons.Delete, 14, Theme.Danger) };
                rem.Click += (s, e) => RemoveSelected();
                menu.Items.Add(rem);
            }

            var show = new MenuItem { Header = "Tampilkan di Explorer", Icon = Icons.Make(Icons.External, 14, Theme.Blue) };
            show.Click += (s, e) =>
            {
                try { Process.Start(new ProcessStartInfo("explorer.exe", "/select,\"" + sel[0].Item.Path + "\"") { UseShellExecute = true }); }
                catch { }
            };
            menu.Items.Add(show);
            return menu;
        }

        void AddToAlbum(Album a, IEnumerable<MediaItem> items)
        {
            int added = AlbumStore.Instance.Add(a, items.Where(m => m.Exists));
            main.ShowToast(added + " item ditambahkan ke \"" + a.Name + "\"");
        }
    }
}
