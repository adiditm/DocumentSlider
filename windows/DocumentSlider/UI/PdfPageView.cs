using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using Windows.Data.Pdf;

namespace DocumentSlider
{
    /// <summary>
    /// Slide mode of the PDF viewer: exactly one page of the document, fitted to the window.
    /// Wheel / double-click zoom at the cursor and drag to pan, like the image viewer; the page is re-rendered
    /// sharper once the zoom settles.
    /// </summary>
    public sealed class PdfPageView : DocViewBase
    {
        readonly Image img = new Image { Stretch = Stretch.Uniform, HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch };
        readonly AnnotationOverlay overlay = new AnnotationOverlay();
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
        readonly Grid stage = new Grid();
        readonly MatrixTransform tf = new MatrixTransform();
        readonly DispatcherTimer renderTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(180) };
        PdfDocument doc;
        double ratio = 1.414;
        int renderedPx;
        bool rendering, released, dragging;
        double z = 1, tx, ty;
        Point dragFrom;
        double dragTx, dragTy;

        /// <summary>Page to show (0-based); -1 = the last page. Resolved to a real index once the PDF is open.</summary>
        public int Page { get; private set; }
        public int Count { get; private set; }
        /// <summary>Raised when page count / page number became known.</summary>
        public event Action Resolved;

        public override bool CanSwipe => !Annotating && z <= 1.01;

        public PdfPageView(int page)
        {
            Page = page;
            ClipToBounds = true;
            Background = Brushes.Transparent;
            Focusable = true;
            RenderOptions.SetBitmapScalingMode(img, BitmapScalingMode.HighQuality);
            stage.RenderTransform = tf;
            overlay.GetContentRect = ComputePageRect;
            stage.Children.Add(img);
            stage.Children.Add(overlay);
            Children.Add(stage);
            Children.Add(msg);
            SizeChanged += (s, e) => { Apply(); Schedule(); overlay.Refresh(); };
            MouseWheel += OnWheel;
            MouseLeftButtonDown += OnDown;
            MouseMove += OnMove;
            MouseLeftButtonUp += (s, e) => EndDrag();
            LostMouseCapture += (s, e) => dragging = false;
            renderTimer.Tick += (s, e) => { renderTimer.Stop(); RenderNow(); };
        }

        Rect ComputePageRect()
        {
            double vw = ActualWidth, vh = ActualHeight;
            if (vw < 1 || vh < 1 || ratio <= 0) return Rect.Empty;
            double fit = Math.Min(vw, vh / ratio);
            double w = fit, h = fit * ratio;
            return new Rect((vw - w) * 0.5, (vh - h) * 0.5, w, h);
        }

        public override async void Open(MediaItem item)
        {
            msg.Text = "Memuat PDF…";
            try
            {
                doc = await PdfDoc.OpenCachedAsync(item.Path);
                if (released) return;
                int n = (int)doc.PageCount;
                if (n == 0) { msg.Text = "PDF ini tidak berisi halaman."; return; }
                Count = n;
                Page = Page < 0 ? n - 1 : Math.Min(Page, n - 1);
                try
                {
                    var d = doc;
                    int p = Page;
                    ratio = await System.Threading.Tasks.Task.Run(() =>
                    {
                        using (var pg = d.GetPage((uint)p)) return pg.Size.Width > 0 ? pg.Size.Height / pg.Size.Width : 1.414;
                    });
                }
                catch { }
                if (released) return;
                overlay.Bind(AnnotationStore.KeyOf(item.Path), Page);
                Resolved?.Invoke();
                RenderNow();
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
            img.Source = null;
            overlay.Bind(null, 0);
            doc = null;
        }

        public override void SetAnnotationMode(bool enabled, Color color, double width)
        {
            base.SetAnnotationMode(enabled, color, width);
            overlay.PenColor = color;
            overlay.PenWidth = width;
            overlay.IsAnnotating = enabled;
            if (enabled) EndDrag();
        }

        public override bool UndoAnnotation() => overlay.Undo();
        public override bool ClearAnnotations() => overlay.Clear();
        public override bool HasAnnotations() => overlay.HasStrokes();

        // ---- rendering

        void Schedule()
        {
            if (doc == null || released) return;
            renderTimer.Stop();
            renderTimer.Start();
        }

        /// <summary>Pixel width the page needs: its fitted width on screen times the zoom.</summary>
        int NeededPx()
        {
            double aw = ActualWidth, ah = ActualHeight;
            if (aw < 10 || ah < 10) return 0;
            double fit = Math.Min(aw, ah / ratio);
            double dpi = VisualTreeHelper.GetDpi(this).DpiScaleX;
            return (int)Math.Ceiling(fit * dpi * Math.Max(1, z));
        }

        async void RenderNow()
        {
            if (released || doc == null || rendering) return;
            int px = NeededPx();
            if (px == 0) return; // no size yet: SizeChanged will call us again
            if (img.Source != null && renderedPx >= px * 0.95) return;
            rendering = true;
            var d = doc;
            try
            {
                var bmp = await PdfDoc.RenderAsync(d, (uint)Page, px, 4096);
                if (released || d != doc) return;
                img.Source = bmp;
                renderedPx = px;
                msg.Visibility = Visibility.Collapsed;
                overlay.Refresh();
            }
            catch (Exception ex)
            {
                if (!released) msg.Text = "Tidak dapat menampilkan halaman ini.\n" + ex.Message;
            }
            finally
            {
                rendering = false;
                if (!released && img.Source != null && renderedPx < NeededPx() * 0.95) Schedule();
            }
        }

        // ---- zoom / pan (same behaviour as ImageDocView)

        public override void ZoomReset()
        {
            z = 1; tx = ty = 0;
            Apply();
        }

        public override void ZoomBy(double factor)
        {
            ZoomAt(new Point(ActualWidth / 2, ActualHeight / 2), factor);
        }

        void ZoomAt(Point c, double factor)
        {
            double nz = Math.Max(1, Math.Min(12, z * factor));
            double k = nz / z;
            tx = c.X - (c.X - tx) * k;
            ty = c.Y - (c.Y - ty) * k;
            z = nz;
            Apply();
            Schedule();
        }

        void Apply()
        {
            double w = ActualWidth, h = ActualHeight;
            if (z <= 1.0001) { z = 1; tx = ty = 0; }
            else
            {
                tx = Math.Max(w - w * z, Math.Min(0, tx));
                ty = Math.Max(h - h * z, Math.Min(0, ty));
            }
            tf.Matrix = new Matrix(z, 0, 0, z, tx, ty);
            Cursor = z > 1 ? Cursors.Hand : Cursors.Arrow;
        }

        void OnWheel(object sender, MouseWheelEventArgs e)
        {
            ZoomAt(e.GetPosition(this), Math.Pow(1.2, e.Delta / 120.0));
            e.Handled = true;
        }

        void OnDown(object sender, MouseButtonEventArgs e)
        {
            Focus();
            if (Annotating) return;
            if (e.ClickCount == 2)
            {
                if (z > 1.01) ZoomReset();
                else ZoomAt(e.GetPosition(this), 2.5);
                return;
            }
            if (z <= 1.01) return;
            dragging = true;
            dragFrom = e.GetPosition(this);
            dragTx = tx;
            dragTy = ty;
            CaptureMouse();
        }

        void OnMove(object sender, MouseEventArgs e)
        {
            if (!dragging) return;
            Point p = e.GetPosition(this);
            tx = dragTx + (p.X - dragFrom.X);
            ty = dragTy + (p.Y - dragFrom.Y);
            Apply();
        }

        void EndDrag()
        {
            if (!dragging) return;
            dragging = false;
            ReleaseMouseCapture();
        }
    }
}
