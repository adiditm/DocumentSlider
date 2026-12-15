using System;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>Base class of the three document views (image / PDF / Word).</summary>
    public abstract class DocViewBase : Grid
    {
        /// <summary>True when the content is at "fit" zoom, so a horizontal swipe should change document.</summary>
        public virtual bool CanSwipe => true;
        public virtual void ZoomBy(double factor) { }
        public virtual void ZoomReset() { }
        public abstract void Open(MediaItem item);
        public virtual void Release() { }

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
        readonly List<MediaItem> items;
        int index = -1;
        DocViewBase current;
        readonly Grid host = new Grid { Background = new SolidColorBrush(Color.FromRgb(0x1A, 0x1A, 0x1A)), ClipToBounds = true };
        readonly Border toolbar;
        readonly TextBlock nameText;
        readonly Button prevBtn, nextBtn, modeBtn;
        bool slide;
        bool fullscreen;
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

            var root = new DockPanel { LastChildFill = true };

            var bar = new DockPanel { LastChildFill = true };
            prevBtn = Theme.Btn("◀", Theme.OnDark, () => Step(-1), "Sebelumnya (←)");
            nextBtn = Theme.Btn("▶", Theme.OnDark, () => Step(1), "Berikutnya (→)");
            var zoomOut = Theme.Btn("－", Theme.OnDark, () => current?.ZoomBy(1 / 1.25), "Perkecil (-)");
            var zoomIn = Theme.Btn("＋", Theme.OnDark, () => current?.ZoomBy(1.25), "Perbesar (+)");
            var fit = Theme.Btn("Pas", Theme.OnDark, () => current?.ZoomReset(), "Ukuran pas layar (0)");
            var full = Theme.Btn("⛶", Theme.OnDark, ToggleFullscreen, "Layar penuh (F11)");
            var close = Theme.Btn("✕", Theme.OnDark, Close, "Tutup (Esc)");
            foreach (var b in new[] { prevBtn, nextBtn }) { DockPanel.SetDock(b, Dock.Left); bar.Children.Add(b); }
            slide = Settings.Data.PdfSlide;
            modeBtn = Theme.Btn("", Theme.OnDark, ToggleMode, "PDF: ganti antara scroll per dokumen dan satu slide per halaman (P)");
            bool anyPdf = items.Exists(m => m.Kind == Kinds.Pdf);
            modeBtn.Visibility = anyPdf ? Visibility.Visible : Visibility.Collapsed;
            UpdateModeButton();
            foreach (var b in new[] { close, full, fit, zoomIn, zoomOut, modeBtn }) { DockPanel.SetDock(b, Dock.Right); bar.Children.Add(b); }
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
            root.Children.Add(host);
            Content = root;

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
            modeBtn.Content = slide ? "PDF: Slide ⇄" : "PDF: Scroll ⇄";
        }

        /// <summary>Header text and prev/next buttons for the current document (and page, in slide mode).</summary>
        void UpdateChrome()
        {
            if (index < 0) return;
            var it = items[index];
            var pv = current as PdfPageView;
            bool pages = pv != null && pv.Count > 0;
            string t = it.Name + "     •     " + (index + 1) + " / " + items.Count;
            if (pages) t += "     •     Halaman " + (pv.Page + 1) + " / " + pv.Count;
            nameText.Text = t;
            Title = it.Name + " – Document Slider";
            prevBtn.IsEnabled = index > 0 || (pages && pv.Page > 0);
            nextBtn.IsEnabled = index < items.Count - 1 || (pages && pv.Page < pv.Count - 1);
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
                    if (fullscreen) ToggleFullscreen(); else Close();
                    return true;
                case "F11":
                    ToggleFullscreen(); return true;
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
        }
    }
}
