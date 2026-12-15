using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using Windows.Data.Pdf;

namespace DocumentSlider
{
    /// <summary>
    /// PDF viewer: all pages stacked vertically, only the pages near the viewport are rendered
    /// (Windows built-in PDF engine). Ctrl+wheel / +/- zoom, wheel scrolls.
    /// </summary>
    public sealed class PdfDocView : DocViewBase
    {
        sealed class Slot
        {
            public Border Frame;
            public Image Img;
            public AnnotationOverlay Overlay;
            public double Ratio = 1.414;
            public int RenderedPx;
            public bool Rendering;
        }

        readonly ScrollViewer sv = new ScrollViewer
        {
            HorizontalScrollBarVisibility = ScrollBarVisibility.Auto,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            Focusable = true,
            Background = new SolidColorBrush(Color.FromRgb(0x4A, 0x4A, 0x4A))
        };
        readonly StackPanel stack = new StackPanel { HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 8, 0, 0) };
        readonly TextBlock msg = new TextBlock
        {
            Foreground = Brushes.Gainsboro,
            FontSize = 15,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
            TextAlignment = TextAlignment.Center,
            TextWrapping = TextWrapping.Wrap,
            MaxWidth = 520
        };
        readonly Border badge;
        readonly TextBlock badgeText;
        readonly DispatcherTimer renderTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(70) };
        readonly DispatcherTimer badgeTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(1400) };
        readonly List<Slot> slots = new List<Slot>();
        PdfDocument doc;
        string docKey;
        Color penColor = Color.FromRgb(0xE5, 0x39, 0x35);
        double penWidth = 0.007;
        int lastDrawnPage = -1;
        double zoom = 1;
        bool released;

        public override bool CanSwipe => !Annotating && zoom <= 1.01;

        public PdfDocView()
        {
            Focusable = true;
            sv.Content = stack;
            Children.Add(sv);
            Children.Add(msg);
            badgeText = new TextBlock { Foreground = Brushes.White, FontSize = 14, Margin = new Thickness(14, 6, 14, 6) };
            badge = new Border
            {
                Background = new SolidColorBrush(Color.FromArgb(0xCC, 0, 0, 0)),
                CornerRadius = new CornerRadius(16),
                Child = badgeText,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Bottom,
                Margin = new Thickness(0, 0, 0, 18),
                Visibility = Visibility.Collapsed,
                IsHitTestVisible = false
            };
            Children.Add(badge);

            sv.ScrollChanged += (s, e) => { Schedule(); ShowBadge(); };
            sv.SizeChanged += (s, e) => { Relayout(); Schedule(); };
            sv.PreviewMouseWheel += OnWheel;
            sv.PreviewMouseLeftButtonDown += (s, e) =>
            {
                sv.Focus();
                if (!Annotating && e.ClickCount == 2) { if (zoom > 1.01) ZoomReset(); else ZoomBy(2); }
            };
            renderTimer.Tick += (s, e) => { renderTimer.Stop(); RenderVisible(); };
            badgeTimer.Tick += (s, e) => { badgeTimer.Stop(); badge.Visibility = Visibility.Collapsed; };
            GotFocus += (s, e) => sv.Focus();
        }

        public override async void Open(MediaItem item)
        {
            msg.Text = "Memuat PDF…";
            docKey = AnnotationStore.KeyOf(item.Path);
            lastDrawnPage = -1;
            try
            {
                doc = await PdfDoc.OpenCachedAsync(item.Path);
                if (released) return;
                uint n = doc.PageCount;
                if (n == 0) { msg.Text = "PDF ini tidak berisi halaman."; return; }
                var d = doc;
                double[] ratios = await Task.Run(() => PdfDoc.Ratios(d));
                if (released) return;
                for (int i = 0; i < n; i++)
                {
                    var img = new Image { Stretch = Stretch.Fill };
                    RenderOptions.SetBitmapScalingMode(img, BitmapScalingMode.HighQuality);
                    var ov = new AnnotationOverlay
                    {
                        PenColor = penColor,
                        PenWidth = penWidth,
                        IsAnnotating = Annotating
                    };
                    ov.Bind(docKey, i);
                    ov.StrokeAdded += p => lastDrawnPage = p;
                    var pageGrid = new Grid();
                    pageGrid.Children.Add(img);
                    pageGrid.Children.Add(ov);
                    var frame = new Border { Background = Brushes.White, Child = pageGrid, Margin = new Thickness(0, 0, 0, 10), HorizontalAlignment = HorizontalAlignment.Center };
                    slots.Add(new Slot { Frame = frame, Img = img, Overlay = ov, Ratio = ratios[i] });
                    stack.Children.Add(frame);
                }
                msg.Visibility = Visibility.Collapsed;
                Relayout();
                Schedule();
                sv.Focus();
                ShowBadge();
                if (StartPage > 0)
                {
                    int target = Math.Min(StartPage, slots.Count - 1);
                    // wait until the window has its final size, then jump to that page
                    await Dispatcher.InvokeAsync(() =>
                    {
                        sv.UpdateLayout();
                        Relayout();
                        sv.UpdateLayout();
                        sv.ScrollToVerticalOffset(OffsetOfPage(target));
                    }, DispatcherPriority.Loaded);
                    Schedule();
                    ShowBadge();
                }
            }
            catch (Exception ex)
            {
                if (released) return;
                string m = ex.Message ?? "";
                msg.Text = "Tidak dapat membuka PDF ini.\n" + (m.Contains("password", StringComparison.OrdinalIgnoreCase) || ex.HResult == unchecked((int)0x80070056)
                    ? "Dokumen dilindungi kata sandi." : m);
            }
        }

        public override void Release()
        {
            released = true;
            renderTimer.Stop();
            badgeTimer.Stop();
            foreach (var s in slots)
            {
                s.Img.Source = null;
                s.Overlay?.Bind(null, 0);
            }
            slots.Clear();
            stack.Children.Clear();
            doc = null;
            docKey = null;
            lastDrawnPage = -1;
        }

        public override void SetAnnotationMode(bool enabled, Color color, double width)
        {
            base.SetAnnotationMode(enabled, color, width);
            penColor = color;
            penWidth = width;
            foreach (var s in slots)
            {
                if (s.Overlay == null) continue;
                s.Overlay.PenColor = color;
                s.Overlay.PenWidth = width;
                s.Overlay.IsAnnotating = enabled;
            }
        }

        int TargetPage()
        {
            if (slots.Count == 0) return -1;
            int cur = CurrentPage;
            if (lastDrawnPage >= 0 && lastDrawnPage < slots.Count && Math.Abs(lastDrawnPage - cur) <= 1)
                return lastDrawnPage;
            return cur;
        }

        public override bool UndoAnnotation()
        {
            int p = TargetPage();
            return p >= 0 && slots[p].Overlay != null && slots[p].Overlay.Undo();
        }

        public override bool ClearAnnotations()
        {
            int p = TargetPage();
            return p >= 0 && slots[p].Overlay != null && slots[p].Overlay.Clear();
        }

        public override bool HasAnnotations()
        {
            int p = TargetPage();
            return p >= 0 && slots[p].Overlay != null && slots[p].Overlay.HasStrokes();
        }

        // ---- layout

        double BaseWidth()
        {
            if (slots.Count == 0) return 100;
            double vw = Math.Max(100, sv.ViewportWidth - 28), vh = Math.Max(100, sv.ViewportHeight - 16);
            double w = Math.Min(vw, vh / slots[0].Ratio); // first page fits completely in the window
            return Math.Max(80, w) * zoom;
        }

        void Relayout()
        {
            if (slots.Count == 0) return;
            double w = BaseWidth();
            foreach (var s in slots)
            {
                s.Frame.Width = w;
                s.Frame.Height = Math.Max(10, w * s.Ratio);
            }
        }

        public override void ZoomReset()
        {
            SetZoom(1);
        }

        public override void ZoomBy(double factor)
        {
            SetZoom(zoom * factor);
        }

        void SetZoom(double z)
        {
            z = Math.Max(0.25, Math.Min(6, z));
            if (Math.Abs(z - zoom) < 0.0001) return;
            double rel = sv.ExtentHeight > 0 ? (sv.VerticalOffset + sv.ViewportHeight / 2) / sv.ExtentHeight : 0;
            zoom = z;
            Relayout();
            sv.UpdateLayout();
            sv.ScrollToVerticalOffset(rel * sv.ExtentHeight - sv.ViewportHeight / 2);
            if (zoom <= 1.01) sv.ScrollToHorizontalOffset(0);
            Schedule();
            ShowBadge();
        }

        void OnWheel(object sender, MouseWheelEventArgs e)
        {
            if (Keyboard.Modifiers == ModifierKeys.Control)
            {
                ZoomBy(Math.Pow(1.15, e.Delta / 120.0));
                e.Handled = true;
            }
            else if (Keyboard.Modifiers == ModifierKeys.Shift)
            {
                sv.ScrollToHorizontalOffset(sv.HorizontalOffset - e.Delta);
                e.Handled = true;
            }
            else
            {
                sv.ScrollToVerticalOffset(sv.VerticalOffset - e.Delta);
                e.Handled = true;
            }
        }

        // ---- rendering only what is near the viewport

        void Schedule()
        {
            renderTimer.Stop();
            renderTimer.Start();
        }

        void RenderVisible()
        {
            if (released || doc == null || slots.Count == 0) return;
            double top = sv.VerticalOffset, vh = sv.ViewportHeight;
            double dpi = VisualTreeHelper.GetDpi(this).DpiScaleX;
            double y = stack.Margin.Top;
            for (int i = 0; i < slots.Count; i++)
            {
                var s = slots[i];
                double h = s.Frame.Height + s.Frame.Margin.Bottom;
                double pageTop = y, pageBottom = y + h;
                y += h;
                bool near = pageBottom > top - vh && pageTop < top + vh * 2;
                bool far = pageBottom < top - vh * 3 || pageTop > top + vh * 4;
                if (far && s.Img.Source != null)
                {
                    s.Img.Source = null;
                    s.RenderedPx = 0;
                }
                if (!near || s.Rendering) continue;
                int need = (int)Math.Ceiling(s.Frame.Width * dpi);
                if (s.RenderedPx >= need * 0.95 && s.Img.Source != null) continue;
                RenderPage(i, need);
            }
        }

        async void RenderPage(int i, int px)
        {
            var s = slots[i];
            s.Rendering = true;
            var d = doc;
            try
            {
                var bmp = await PdfDoc.RenderAsync(d, (uint)i, px);
                if (released || d != doc) return;
                s.Img.Source = bmp;
                s.RenderedPx = px;
            }
            catch { }
            finally
            {
                s.Rendering = false;
                if (!released) Schedule();
            }
        }

        double OffsetOfPage(int page)
        {
            double y = stack.Margin.Top;
            for (int i = 0; i < page && i < slots.Count; i++) y += slots[i].Frame.Height + slots[i].Frame.Margin.Bottom;
            return y - stack.Margin.Top;
        }

        public override int CurrentPage
        {
            get
            {
                if (slots.Count == 0) return 0;
                double mid = sv.VerticalOffset + sv.ViewportHeight / 2, y = stack.Margin.Top;
                for (int i = 0; i < slots.Count; i++)
                {
                    y += slots[i].Frame.Height + slots[i].Frame.Margin.Bottom;
                    if (y >= mid) return i;
                }
                return slots.Count - 1;
            }
        }

        void ShowBadge()
        {
            if (slots.Count == 0 || released) return;
            int page = CurrentPage + 1;
            badgeText.Text = "Halaman " + page + " / " + slots.Count + (Math.Abs(zoom - 1) > 0.01 ? "   •   " + Math.Round(zoom * 100) + "%" : "");
            badge.Visibility = Visibility.Visible;
            badgeTimer.Stop();
            badgeTimer.Start();
        }
    }
}
