using System;
using System.Collections.Generic;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace DocumentSlider
{
    /// <summary>A screen shown inside the main window.</summary>
    public interface IView
    {
        string Title { get; }
        void OnResume();
    }

    /// <summary>Main window: teal header (back button + title) and a stack of screens.</summary>
    public sealed class MainWindow : Window
    {
        readonly ContentControl host = new ContentControl { IsTabStop = false };
        readonly TextBlock titleText;
        readonly TextBlock toast;
        readonly Border toastPill;
        readonly Button backBtn;
        readonly Stack<UserControl> stack = new Stack<UserControl>();
        readonly DispatcherTimer toastTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(3) };
        UserControl current;

        public MainWindow()
        {
            Title = "Document Slider";
            Width = 1180;
            Height = 760;
            MinWidth = 720;
            MinHeight = 480;
            WindowStartupLocation = WindowStartupLocation.CenterScreen;
            try { Icon = BitmapFrame.Create(new Uri("pack://application:,,,/app.ico")); } catch { }

            var root = new Grid();
            root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            root.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

            var header = new DockPanel { Background = Theme.HeaderGradient, LastChildFill = true, Height = 52 };
            backBtn = Theme.IconBtn(Icons.Back, "Kembali", Theme.OnDark, Back, "Kembali (Esc)");
            backBtn.VerticalAlignment = VerticalAlignment.Center;
            backBtn.Margin = new Thickness(8, 0, 4, 0);
            DockPanel.SetDock(backBtn, Dock.Left);
            header.Children.Add(backBtn);
            toast = new TextBlock
            {
                Foreground = Brushes.White,
                VerticalAlignment = VerticalAlignment.Center,
                FontSize = 12.5,
                FontWeight = FontWeights.SemiBold
            };
            toastPill = new Border
            {
                Background = new SolidColorBrush(Color.FromArgb(0x33, 0xFF, 0xFF, 0xFF)),
                CornerRadius = new CornerRadius(12),
                Padding = new Thickness(12, 4, 12, 4),
                Margin = new Thickness(0, 0, 14, 0),
                VerticalAlignment = VerticalAlignment.Center,
                Visibility = Visibility.Collapsed,
                Child = toast
            };
            DockPanel.SetDock(toastPill, Dock.Right);
            header.Children.Add(toastPill);

            var titleRow = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(10, 0, 8, 0) };
            var titleIcon = new Border
            {
                Width = 28,
                Height = 28,
                CornerRadius = new CornerRadius(7),
                Background = new SolidColorBrush(Color.FromArgb(0x28, 0xFF, 0xFF, 0xFF)),
                Margin = new Thickness(0, 0, 10, 0),
                Child = Icons.Make(Icons.Album, 16, Brushes.White)
            };
            titleText = new TextBlock
            {
                Foreground = Brushes.White,
                FontSize = 18,
                FontWeight = FontWeights.SemiBold,
                VerticalAlignment = VerticalAlignment.Center,
                TextTrimming = TextTrimming.CharacterEllipsis
            };
            titleRow.Children.Add(titleIcon);
            titleRow.Children.Add(titleText);
            header.Children.Add(titleRow);
            Grid.SetRow(header, 0);
            root.Children.Add(header);

            Grid.SetRow(host, 1);
            root.Children.Add(host);
            Content = root;

            toastTimer.Tick += (s, e) => { toastTimer.Stop(); toast.Text = ""; toastPill.Visibility = Visibility.Collapsed; };
            PreviewKeyDown += OnPreviewKeyDown;
            PreviewMouseDown += (s, e) =>
            {
                if (e.ChangedButton == MouseButton.XButton1) { Back(); e.Handled = true; }
            };

            Show(new HomeView(this));
        }

        void OnPreviewKeyDown(object sender, KeyEventArgs e)
        {
            if (Keyboard.FocusedElement is TextBox) return;
            if ((e.Key == Key.Escape || (e.Key == Key.Left && Keyboard.Modifiers == ModifierKeys.Alt)) && stack.Count > 0)
            {
                Back();
                e.Handled = true;
            }
        }

        void Show(UserControl v)
        {
            current = v;
            host.Content = v;
            backBtn.Visibility = stack.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
            RefreshTitle();
        }

        public void Navigate(UserControl v)
        {
            if (current != null) stack.Push(current);
            Show(v);
        }

        public void Back()
        {
            if (stack.Count == 0) return;
            Show(stack.Pop());
            (current as IView)?.OnResume();
        }

        public void RefreshTitle()
        {
            string t = (current as IView)?.Title;
            titleText.Text = string.IsNullOrEmpty(t) ? "Document Slider" : t;
            Title = string.IsNullOrEmpty(t) ? "Document Slider" : t + " – Document Slider";
        }

        public void ShowToast(string msg)
        {
            toast.Text = msg;
            toastPill.Visibility = string.IsNullOrEmpty(msg) ? Visibility.Collapsed : Visibility.Visible;
            toastTimer.Stop();
            toastTimer.Start();
        }

        // ---- shortcuts used by several screens

        public void OpenFolder(string dir)
        {
            Settings.AddRecent(dir);
            var v = new BrowserView(this, BrowserMode.Folder, null);
            Navigate(v);
            v.LoadFolder(dir);
        }

        public void PickAndOpenFolder()
        {
            var dlg = new Microsoft.Win32.OpenFolderDialog { Title = "Pilih folder yang akan dibuka" };
            string last = Settings.Data.LastFolder;
            if (!string.IsNullOrEmpty(last) && Directory.Exists(last)) dlg.InitialDirectory = last;
            if (dlg.ShowDialog(this) == true) OpenFolder(dlg.FolderName);
        }

        public void OpenFilePicker()
        {
            var v = new BrowserView(this, BrowserMode.PickForOpen, null);
            Navigate(v);
            v.StartPick();
        }

        public void OpenAlbum(Album a)
        {
            var v = new BrowserView(this, BrowserMode.Album, a);
            Navigate(v);
            v.LoadAlbum();
        }

        /// <summary>Photo Document: pick photos, crop the document area and save (optionally straight into <paramref name="album"/>).</summary>
        public void OpenPhotoDocument(Album album = null)
        {
            var v = new PhotoDocView(this, album);
            Navigate(v);
            v.Begin();
        }

        public void OpenAlbumList()
        {
            Navigate(new AlbumListView(this));
        }
    }
}
