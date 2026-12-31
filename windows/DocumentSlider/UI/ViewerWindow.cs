using System;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;

namespace DocumentSlider
{
    /// <summary>Base class of the three document views (image / PDF / Word).</summary>
    public abstract class DocViewBase : Grid
    {
        /// <summary>True when the content is at "fit" zoom, so a horizontal swipe should change document.</summary>
        public virtual bool CanSwipe => true;
        protected bool Annotating { get; private set; }
        public virtual void ZoomBy(double factor) { }
        public virtual void ZoomReset() { }
        public abstract void Open(MediaItem item);
        public virtual void Release() { }
        public virtual void SetAnnotationMode(bool enabled, Color color, double width) { Annotating = enabled; }
        public virtual bool UndoAnnotation() => false;
        public virtual bool ClearAnnotations() => false;
        public virtual bool HasAnnotations() => false;

        /// <summary>PDF scroll view: page (0-based) in the middle of the window.</summary>
        public virtual int CurrentPage => 0;
        /// <summary>PDF scroll view: page (0-based) to scroll to once the document is loaded.</summary>
        public int StartPage;

        /// <summary>Raised for keys the embedded browser swallowed (ArrowLeft, ArrowRight, Escape, F11).</summary>
        public event Action<string> KeyPressed;
        protected void RaiseKey(string k) => KeyPressed?.Invoke(k);
    }

    /// <summary>Full-window viewer: ← → (or swipe) move through the list in its given order.</summary>
    public sealed class ViewerWindow : Window
    {
        static readonly string[] Palette =
        {
            "#FFE53935", "#FF1E88E5", "#FF43A047", "#FFFDD835",
            "#FFFB8C00", "#FF8E24AA", "#FF111111", "#FFFFFFFF"
        };
        static readonly double[] Widths = { 0.0035, 0.007, 0.014 };
        static readonly string[] WidthLabels = { "Tipis", "Sedang", "Tebal" };

        readonly List<MediaItem> items;
        int index = -1;
        DocViewBase current;
        readonly Grid host = new Grid { Background = new SolidColorBrush(Color.FromRgb(0x1A, 0x1A, 0x1A)), ClipToBounds = true };
        readonly Border toolbar, annBar;
        readonly TextBlock nameText;
        readonly Button prevBtn, nextBtn, rotateBtn, modeBtn, annotateBtn;
        readonly List<(Button btn, Ellipse ring, Color col)> swatches = new List<(Button, Ellipse, Color)>();
        readonly List<(Button btn, double w)> widthBtns = new List<(Button, double)>();
        readonly Ellipse customDot;
        bool slide;
        bool fullscreen;
        bool annotating;
        Color penColor;
        double penWidth;
        WindowState prevState;
        WindowStyle prevStyle;
        Point swipeStart;
        bool swipeTracking;

        public ViewerWindow(List<MediaItem> items, int start)
        {
            this.items = items;
            Title = "Document Slider";
            Width = 1100;
            Height = 760;
            WindowStartupLocation = WindowStartupLocation.CenterOwner;
            WindowState = WindowState.Maximized;
            Background = Brushes.Black;
            try { Icon = BitmapFrame.Create(new Uri("pack://application:,,,/app.ico")); } catch { }

            penColor = AnnotationStore.ParseColor(Settings.Data.PenColor);
            penWidth = Settings.Data.PenWidth > 0 ? Settings.Data.PenWidth : Widths[1];

            var root = new DockPanel { LastChildFill = true };

            var bar = new DockPanel { LastChildFill = true };
            prevBtn = Theme.IconBtn(Icons.Prev, null, Theme.OnDark, () => Step(-1), "Sebelumnya (←)", 18);
            nextBtn = Theme.IconBtn(Icons.Next, null, Theme.OnDark, () => Step(1), "Berikutnya (→)", 18);
            var zoomOut = Theme.IconBtn(Icons.ZoomOut, null, Theme.OnDark, () => current?.ZoomBy(1 / 1.25), "Perkecil (-)", 17);
            var zoomIn = Theme.IconBtn(Icons.ZoomIn, null, Theme.OnDark, () => current?.ZoomBy(1.25), "Perbesar (+)", 17);
            var fit = Theme.IconBtn(Icons.Fit, "Pas", Theme.OnDark, () => current?.ZoomReset(), "Ukuran pas layar (0)", 15);
            var full = Theme.IconBtn(Icons.Fullscreen, null, Theme.OnDark, ToggleFullscreen, "Layar penuh (F11)", 17);
            var close = Theme.IconBtn(Icons.Close, null, Theme.OnDark, Close, "Tutup (Esc)", 17);
            foreach (var b in new[] { prevBtn, nextBtn }) { DockPanel.SetDock(b, Dock.Left); bar.Children.Add(b); }
            slide = Settings.Data.PdfSlide;
            modeBtn = Theme.IconBtn(Icons.PdfMode, "", Theme.OnDark, ToggleMode, "PDF: ganti antara scroll per dokumen dan satu slide per halaman (P)", 15);
            bool anyPdf = items.Exists(m => m.Kind == Kinds.Pdf);
            modeBtn.Visibility = anyPdf ? Visibility.Visible : Visibility.Collapsed;
            UpdateModeButton();
            annotateBtn = Theme.IconBtn(Icons.Edit, "Anotasi", Theme.OnDark, () => SetAnnotating(!annotating), "Mode anotasi / pensil (A)", 15);
            rotateBtn = Theme.IconBtn(Icons.Rotate, "Putar", Theme.OnDark, RotateCurrent, "Putar halaman atau gambar secara permanen (R)", 15);
            foreach (var b in new[] { close, full, fit, zoomIn, zoomOut, modeBtn, rotateBtn, annotateBtn }) { DockPanel.SetDock(b, Dock.Right); bar.Children.Add(b); }
            nameText = new TextBlock
            {
                Foreground = Brushes.White,
                FontSize = 14,
                VerticalAlignment = VerticalAlignment.Center,
                HorizontalAlignment = HorizontalAlignment.Center,
                TextTrimming = TextTrimming.CharacterEllipsis,
                Margin = new Thickness(10, 0, 10, 0)
            };
            bar.Children.Add(nameText);
            toolbar = new Border { Background = Theme.DarkBar, Child = bar, Height = 42 };
            DockPanel.SetDock(toolbar, Dock.Top);
            root.Children.Add(toolbar);

            annBar = BuildAnnotationBar(out customDot);
            annBar.Visibility = Visibility.Collapsed;
            DockPanel.SetDock(annBar, Dock.Top);
            root.Children.Add(annBar);

            root.Children.Add(host);
            Content = root;

            RefreshAnnotationBar();
            PreviewKeyDown += OnKey;
            PreviewMouseDown += OnMouseDown;
            PreviewMouseUp += OnMouseUp;
            PreviewTouchDown += OnTouchDown;
            PreviewTouchUp += OnTouchUp;
            Closed += (s, e) => current?.Release();
            Loaded += (s, e) => ShowIndex(Math.Max(0, Math.Min(start, items.Count - 1)), 0, 0, false);
        }

        // ------------------------------------------------------------------ navigation

        /// <summary>In slide mode a step moves one PDF page; past the first/last page it moves to the next/previous document.</summary>
        void Step(int d)
        {
            if (current is PdfPageView pv && pv.Count > 0)
            {
                int np = pv.Page + d;
                if (np >= 0 && np < pv.Count) { ShowIndex(index, d, np, true); return; }
            }
            int n = index + d;
            if (n < 0 || n >= items.Count) return;
            // going back into a PDF in slide mode lands on its last page
            int page = (d < 0 && slide && items[n].Kind == Kinds.Pdf) ? -1 : 0;
            ShowIndex(n, d, page, false);
        }

        void ToggleMode()
        {
            int page = 0;
            if (current is PdfPageView pv) page = Math.Max(0, pv.Page);
            else if (current is PdfDocView dv) page = dv.CurrentPage;
            slide = !slide;
            Settings.Data.PdfSlide = slide;
            Settings.Save();
            UpdateModeButton();
            if (index >= 0 && items[index].Kind == Kinds.Pdf) ShowIndex(index, 0, page, true);
        }

        void UpdateModeButton()
        {
            Theme.SetIconBtn(modeBtn, Icons.PdfMode, slide ? "PDF: Slide" : "PDF: Scroll", 15);
        }

        /// <summary>Header text and prev/next buttons for the current document (and page, in slide mode).</summary>
        void UpdateChrome()
        {
            if (index < 0) return;
            var it = items[index];
            var pv = current as PdfPageView;
            bool pages = pv != null && pv.Count > 0;
            string markPart = string.IsNullOrEmpty(it.Mark) ? "" : "  [" + it.Mark + "]";
            string t = it.Name + markPart + "     •     " + (index + 1) + " / " + items.Count;
            if (pages) t += "     •     Halaman " + (pv.Page + 1) + " / " + pv.Count;
            nameText.Text = t;
            Title = it.Name + markPart + " – Document Slider";
            prevBtn.IsEnabled = index > 0 || (pages && pv.Page > 0);
            nextBtn.IsEnabled = index < items.Count - 1 || (pages && pv.Page < pv.Count - 1);
            rotateBtn.Visibility = (!annotating && MediaRotator.CanRotate(it)) ? Visibility.Visible : Visibility.Collapsed;
        }

        void RotateCurrent()
        {
            if (index < 0 || index >= items.Count) return;
            var it = items[index];
            if (!MediaRotator.CanRotate(it)) return;

            int targetPage = -1;
            int resumePage = 0;
            if (current is PdfPageView pv)
            {
                targetPage = Math.Max(0, pv.Page);
                resumePage = targetPage;
            }
            else if (current is PdfDocView dv)
            {
                targetPage = dv.CurrentPage;
                resumePage = Math.Max(0, targetPage);
            }

            bool saved = RotateDialog.Show(this, new[] { it }, it.Kind == Kinds.Pdf ? targetPage : -1, async () =>
            {
                current?.Release();
                PdfDoc.InvalidateCache(it.Path);
                await System.Threading.Tasks.Task.CompletedTask;
            });

            if (saved)
            {
                items[index] = MediaItem.FromPath(it.Path, it.Kind, it.Mark);
                ShowIndex(index, 0, resumePage, true);
            }
        }

        void ShowIndex(int i, int dir, int page, bool force)
        {
            if (items.Count == 0) return;
            i = Math.Max(0, Math.Min(i, items.Count - 1));
            if (!force && i == index && current != null) return;
            index = i;
            var it = items[i];

            if (current != null)
            {
                current.KeyPressed -= OnViewKey;
                if (current is PdfPageView old) old.Resolved -= UpdateChrome;
                current.Release();
                host.Children.Remove(current);
            }
            DocViewBase v;
            if (it.Kind == Kinds.Image) v = new ImageDocView();
            else if (it.Kind == Kinds.Pdf)
            {
                if (slide)
                {
                    var pv = new PdfPageView(page);
                    pv.Resolved += UpdateChrome;
                    v = pv;
                }
                else v = new PdfDocView { StartPage = Math.Max(0, page) };
            }
            else v = new WordDocView();
            v.KeyPressed += OnViewKey;
            current = v;
            host.Children.Add(v);
            v.Open(it);
            v.SetAnnotationMode(annotating, penColor, penWidth);
            UpdateChrome();

            if (dir != 0 && !(v is WordDocView))
            {
                var tt = new TranslateTransform(dir * 90, 0);
                v.RenderTransform = tt;
                tt.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(dir * 90, 0, TimeSpan.FromMilliseconds(170))
                { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });
                v.BeginAnimation(OpacityProperty, new DoubleAnimation(0.2, 1, TimeSpan.FromMilliseconds(170)));
            }
            Dispatcher.BeginInvoke(new Action(() => v.Focus()), System.Windows.Threading.DispatcherPriority.Input);
        }

        // ------------------------------------------------------------------ input

        void OnViewKey(string key)
        {
            Dispatcher.BeginInvoke(new Action(() => HandleKey(key)));
        }

        void OnKey(object sender, KeyEventArgs e)
        {
            if (annotating && e.Key == Key.Z && (Keyboard.Modifiers & ModifierKeys.Control) == ModifierKeys.Control)
            {
                current?.UndoAnnotation();
                e.Handled = true;
                return;
            }
            if ((Keyboard.Modifiers & (ModifierKeys.Control | ModifierKeys.Alt)) != 0) return;
            string k = e.Key == Key.System ? e.SystemKey.ToString() : e.Key.ToString();
            if (HandleKey(k)) e.Handled = true;
        }

        bool HandleKey(string key)
        {
            switch (key)
            {
                case "Left":
                case "ArrowLeft":
                    Step(-1); return true;
                case "Right":
                case "ArrowRight":
                    Step(1); return true;
                case "Escape":
                case "Esc":
                    if (annotating) SetAnnotating(false);
                    else if (fullscreen) ToggleFullscreen();
                    else Close();
                    return true;
                case "F11":
                    ToggleFullscreen(); return true;
                case "A":
                    SetAnnotating(!annotating); return true;
                case "R":
                    if (!annotating) RotateCurrent(); return true;
                case "CtrlZ":
                    if (annotating) { current?.UndoAnnotation(); return true; }
                    return false;
                case "P":
                    if (modeBtn.Visibility == Visibility.Visible) { ToggleMode(); return true; }
                    return false;
                case "Add":
                case "OemPlus":
                    current?.ZoomBy(1.25); return true;
                case "Subtract":
                case "OemMinus":
                    current?.ZoomBy(1 / 1.25); return true;
                case "D0":
                case "NumPad0":
                    current?.ZoomReset(); return true;
            }
            return false;
        }

        void OnMouseDown(object sender, MouseButtonEventArgs e)
        {
            if (e.ChangedButton == MouseButton.XButton1) { Step(-1); e.Handled = true; return; }
            if (e.ChangedButton == MouseButton.XButton2) { Step(1); e.Handled = true; return; }
            if (e.ChangedButton == MouseButton.Left && e.StylusDevice == null && current != null && current.CanSwipe)
            {
                swipeStart = e.GetPosition(host);
                swipeTracking = host.IsMouseOver;
            }
        }

        void OnMouseUp(object sender, MouseButtonEventArgs e)
        {
            if (e.ChangedButton != MouseButton.Left || e.StylusDevice != null || !swipeTracking) return;
            swipeTracking = false;
            EvaluateSwipe(e.GetPosition(host));
        }

        void OnTouchDown(object sender, TouchEventArgs e)
        {
            if (current == null || !current.CanSwipe) return;
            swipeStart = e.GetTouchPoint(host).Position;
            swipeTracking = true;
        }

        void OnTouchUp(object sender, TouchEventArgs e)
        {
            if (!swipeTracking) return;
            swipeTracking = false;
            EvaluateSwipe(e.GetTouchPoint(host).Position);
        }

        void EvaluateSwipe(Point end)
        {
            double dx = end.X - swipeStart.X, dy = end.Y - swipeStart.Y;
            if (Math.Abs(dx) < 140 || Math.Abs(dx) < Math.Abs(dy) * 1.8) return;
            Step(dx < 0 ? 1 : -1);
        }

        void ToggleFullscreen()
        {
            if (!fullscreen)
            {
                prevState = WindowState;
                prevStyle = WindowStyle;
                WindowState = WindowState.Normal;
                WindowStyle = WindowStyle.None;
                ResizeMode = ResizeMode.NoResize;
                WindowState = WindowState.Maximized;
                Topmost = true;
                toolbar.Visibility = Visibility.Collapsed;
                fullscreen = true;
            }
            else
            {
                Topmost = false;
                toolbar.Visibility = Visibility.Visible;
                WindowStyle = prevStyle;
                ResizeMode = ResizeMode.CanResize;
                WindowState = prevState;
                fullscreen = false;
            }
            annBar.Visibility = annotating ? Visibility.Visible : Visibility.Collapsed;
        }

        // ------------------------------------------------------------------ annotations UI

        Border BuildAnnotationBar(out Ellipse customDotOut)
        {
            var bar = new DockPanel { LastChildFill = false, Margin = new Thickness(8, 0, 8, 0) };

            var left = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            swatches.Clear();
            foreach (string hex in Palette)
            {
                Color col = AnnotationStore.ParseColor(hex);
                var g = new Grid { Width = 26, Height = 26 };
                var ring = new Ellipse
                {
                    Width = 26,
                    Height = 26,
                    Stroke = Brushes.White,
                    StrokeThickness = 2,
                    Visibility = Visibility.Hidden
                };
                var dot = new Ellipse
                {
                    Width = 20,
                    Height = 20,
                    Fill = new SolidColorBrush(col),
                    Stroke = new SolidColorBrush(Color.FromArgb(0x66, 0xFF, 0xFF, 0xFF)),
                    StrokeThickness = 1
                };
                g.Children.Add(ring);
                g.Children.Add(dot);
                var b = new Button
                {
                    Content = g,
                    Style = Theme.OnDark,
                    Padding = new Thickness(2),
                    Margin = new Thickness(2, 0, 2, 0),
                    ToolTip = hex
                };
                b.Click += (s, e) => SetPenColor(col);
                swatches.Add((b, ring, col));
                left.Children.Add(b);
            }

            customDotOut = new Ellipse
            {
                Width = 13,
                Height = 13,
                Fill = new SolidColorBrush(penColor),
                Stroke = Brushes.White,
                StrokeThickness = 1,
                Margin = new Thickness(6, 0, 6, 0),
                VerticalAlignment = VerticalAlignment.Center
            };
            var customPanel = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            customPanel.Children.Add(Icons.Make(Icons.Palette, 15));
            customPanel.Children.Add(customDotOut);
            customPanel.Children.Add(new TextBlock { Text = "Lainnya…", VerticalAlignment = VerticalAlignment.Center });
            var customBtn = new Button { Content = customPanel, Style = Theme.OnDark, ToolTip = "Pilih warna kustom" };
            customBtn.Click += (s, e) =>
            {
                var picked = ColorPickerDialog.Ask(this, penColor);
                if (picked.HasValue) SetPenColor(picked.Value);
            };
            left.Children.Add(customBtn);

            left.Children.Add(new Border
            {
                Width = 1,
                Height = 22,
                Background = new SolidColorBrush(Color.FromRgb(0x47, 0x55, 0x69)),
                Margin = new Thickness(8, 0, 8, 0),
                VerticalAlignment = VerticalAlignment.Center
            });

            widthBtns.Clear();
            double[] dotSizes = { 5, 8, 12 };
            for (int i = 0; i < Widths.Length; i++)
            {
                double w = Widths[i];
                var wp = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
                wp.Children.Add(new Ellipse
                {
                    Width = dotSizes[i],
                    Height = dotSizes[i],
                    Fill = Brushes.White,
                    Margin = new Thickness(0, 0, 6, 0),
                    VerticalAlignment = VerticalAlignment.Center
                });
                wp.Children.Add(new TextBlock { Text = WidthLabels[i], VerticalAlignment = VerticalAlignment.Center });
                var wb = new Button { Content = wp, Style = Theme.OnDark, ToolTip = "Ketebalan garis" };
                wb.Click += (s, e) => SetPenWidth(w);
                widthBtns.Add((wb, w));
                left.Children.Add(wb);
            }
            DockPanel.SetDock(left, Dock.Left);
            bar.Children.Add(left);

            var right = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            var undoBtn = Theme.IconBtn(Icons.Undo, "Undo", Theme.OnDark, () => current?.UndoAnnotation(), "Batalkan coretan terakhir (Ctrl+Z)", 15);
            var clearBtn = Theme.IconBtn(Icons.Delete, "Hapus", Theme.OnDarkDanger, ClearCurrentAnnotations, "Hapus semua coretan di halaman/dokumen ini", 15);
            var doneBtn = Theme.IconBtn(Icons.Check, "Selesai", Theme.OnDarkPrimary, () => SetAnnotating(false), "Keluar mode anotasi (Esc)", 15);
            right.Children.Add(undoBtn);
            right.Children.Add(clearBtn);
            right.Children.Add(doneBtn);
            DockPanel.SetDock(right, Dock.Right);
            bar.Children.Add(right);

            return new Border
            {
                Background = Theme.DarkSubBar,
                BorderBrush = new SolidColorBrush(Color.FromRgb(0x38, 0x44, 0x52)),
                BorderThickness = new Thickness(0, 1, 0, 0),
                Height = 44,
                Child = bar
            };
        }

        void SetAnnotating(bool on)
        {
            annotating = on;
            annBar.Visibility = on ? Visibility.Visible : Visibility.Collapsed;
            annotateBtn.Style = on ? Theme.OnDarkPrimary : Theme.OnDark;
            Theme.SetIconBtn(annotateBtn, Icons.Edit, on ? "Anotasi (Aktif)" : "Anotasi", 15);
            current?.SetAnnotationMode(on, penColor, penWidth);
            RefreshAnnotationBar();
            UpdateChrome();
        }

        void SetPenColor(Color col)
        {
            penColor = col;
            Settings.Data.PenColor = AnnotationStore.ToHex(col);
            Settings.Save();
            current?.SetAnnotationMode(annotating, penColor, penWidth);
            RefreshAnnotationBar();
        }

        void SetPenWidth(double w)
        {
            penWidth = w;
            Settings.Data.PenWidth = w;
            Settings.Save();
            current?.SetAnnotationMode(annotating, penColor, penWidth);
            RefreshAnnotationBar();
        }

        void RefreshAnnotationBar()
        {
            foreach (var (btn, ring, col) in swatches)
            {
                bool sel = col.R == penColor.R && col.G == penColor.G && col.B == penColor.B;
                ring.Visibility = sel ? Visibility.Visible : Visibility.Hidden;
            }
            if (customDot != null) customDot.Fill = new SolidColorBrush(penColor);
            foreach (var (btn, w) in widthBtns)
            {
                bool sel = Math.Abs(w - penWidth) < 0.0005;
                btn.Style = sel ? Theme.OnDarkPrimary : Theme.OnDark;
            }
        }

        void ClearCurrentAnnotations()
        {
            if (current == null || !current.HasAnnotations()) return;
            var ans = MessageBox.Show(this, "Hapus semua coretan pada halaman/dokumen ini?", "Hapus Anotasi",
                MessageBoxButton.YesNo, MessageBoxImage.Question);
            if (ans == MessageBoxResult.Yes) current.ClearAnnotations();
        }
    }
}
