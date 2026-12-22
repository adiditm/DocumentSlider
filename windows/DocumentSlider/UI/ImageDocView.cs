using System;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>Image viewer: fit to window, wheel / double-click zoom at the cursor, drag to pan, plus freehand annotation.</summary>
    public sealed class ImageDocView : DocViewBase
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
        double z = 1, tx, ty;
        bool released, dragging, atFit = true, scrolled;
        Point dragFrom;
        double dragTx, dragTy;

        public override bool CanSwipe => !Annotating && !CanScrollX();

        public ImageDocView()
        {
            ClipToBounds = true;
            Background = Brushes.Transparent;
            Focusable = true;
            RenderOptions.SetBitmapScalingMode(img, BitmapScalingMode.HighQuality);
            stage.RenderTransform = tf;
            overlay.GetContentRect = ComputeImageRect;
            stage.Children.Add(img);
            stage.Children.Add(overlay);
            Children.Add(stage);
            Children.Add(msg);
            SizeChanged += (s, e) =>
            {
                if (atFit && !scrolled) ZoomReset();
                else if (atFit) { z = MinZoom(); Apply(); }
                else Apply();
                overlay.Refresh();
            };
            KeyDown += OnKeyDown;
            MouseWheel += OnWheel;
            MouseLeftButtonDown += OnDown;
            MouseMove += OnMove;
            MouseLeftButtonUp += (s, e) => EndDrag();
            LostMouseCapture += (s, e) => dragging = false;
        }

        Rect ComputeImageRect()
        {
            double vw = ActualWidth, vh = ActualHeight;
            var bmp = img.Source as BitmapSource;
            if (vw < 1 || vh < 1 || bmp == null || bmp.PixelWidth <= 0 || bmp.PixelHeight <= 0)
                return Rect.Empty;
            double iw = bmp.Width > 0 ? bmp.Width : bmp.PixelWidth;
            double ih = bmp.Height > 0 ? bmp.Height : bmp.PixelHeight;
            double scale = Math.Min(vw / iw, vh / ih);
            double w = iw * scale, h = ih * scale;
            return new Rect((vw - w) * 0.5, (vh - h) * 0.5, w, h);
        }

        public override async void Open(MediaItem item)
        {
            msg.Text = "Memuat\u2026";
            overlay.Bind(AnnotationStore.KeyOf(item.Path), 0);
            try
            {
                var bmp = await Task.Run(() => ImageLoader.LoadForView(item.Path));
                if (released) return;
                img.Source = bmp;
                msg.Visibility = Visibility.Collapsed;
                ZoomReset();
                overlay.Refresh();
            }
            catch (Exception ex)
            {
                if (released) return;
                msg.Text = "Tidak dapat membuka gambar ini.\n" + ex.Message;
            }
        }

        public override void Release()
        {
            released = true;
            img.Source = null;
            overlay.Bind(null, 0);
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

        // ---- zoom / pan model
        // z is the zoom relative to the "Uniform" fit (the whole image inside the view).
        // In a landscape window (wider than tall) an image that is taller than the window is shown
        // full-width instead (z = MinZoom() > 1), starting at the top, and scrolls vertically.

        bool Landscape => ActualWidth > ActualHeight;

        double MinZoom()
        {
            Rect r = ComputeImageRect();
            if (r.IsEmpty || !Landscape) return 1;
            return r.Width < ActualWidth - 1 ? ActualWidth / r.Width : 1;
        }

        bool CanScrollX()
        {
            Rect r = ComputeImageRect();
            return !r.IsEmpty && r.Width * z > ActualWidth + 1.5;
        }

        bool CanScrollY()
        {
            Rect r = ComputeImageRect();
            return !r.IsEmpty && r.Height * z > ActualHeight + 1.5;
        }

        public override void ZoomReset()
        {
            atFit = true;
            scrolled = false;
            z = MinZoom();
            Rect r = ComputeImageRect();
            if (r.IsEmpty) { tx = ty = 0; tf.Matrix = Matrix.Identity; return; }
            tx = (ActualWidth - r.Width * z) / 2 - r.X * z;
            // tall content starts at its top edge, otherwise centred
            ty = r.Height * z > ActualHeight ? -r.Y * z : (ActualHeight - r.Height * z) / 2 - r.Y * z;
            Apply();
        }

        public override void ZoomBy(double factor)
        {
            ZoomAt(new Point(ActualWidth / 2, ActualHeight / 2), factor);
        }

        void ZoomAt(Point c, double factor)
        {
            double min = MinZoom();
            if (z <= 0) z = min;
            double max = Math.Max(24, min * 6);
            double nz = Math.Max(min, Math.Min(max, z * factor));
            double k = nz / z;
            tx = c.X - (c.X - tx) * k;
            ty = c.Y - (c.Y - ty) * k;
            z = nz;
            atFit = z <= min + 0.0001;
            if (!atFit) scrolled = true;
            Apply();
        }

        void Apply()
        {
            Rect r = ComputeImageRect();
            double w = ActualWidth, h = ActualHeight;
            if (r.IsEmpty)
            {
                tf.Matrix = Matrix.Identity;
                return;
            }
            double min = MinZoom();
            if (z < min) z = min;

            double cw = r.Width * z, ch = r.Height * z;
            double left = r.X * z + tx, top = r.Y * z + ty;
            left = cw <= w ? (w - cw) / 2 : Math.Max(w - cw, Math.Min(0, left));
            top = ch <= h ? (h - ch) / 2 : Math.Max(h - ch, Math.Min(0, top));
            tx = left - r.X * z;
            ty = top - r.Y * z;

            tf.Matrix = new Matrix(z, 0, 0, z, tx, ty);
            Cursor = (cw > w + 1.5 || ch > h + 1.5) ? Cursors.Hand : Cursors.Arrow;
        }

        void OnWheel(object sender, MouseWheelEventArgs e)
        {
            bool ctrl = (Keyboard.Modifiers & ModifierKeys.Control) != 0;
            // landscape full-width view: the wheel scrolls the page; Ctrl+wheel zooms
            if (!ctrl && CanScrollY() && !CanScrollX())
            {
                ty += e.Delta * 0.9;
                scrolled = true;
                Apply();
                e.Handled = true;
                return;
            }
            ZoomAt(e.GetPosition(this), Math.Pow(1.2, e.Delta / 120.0));
            e.Handled = true;
        }

        void OnKeyDown(object sender, KeyEventArgs e)
        {
            if (!CanScrollY()) return;
            double step = 80;
            double page = Math.Max(120, ActualHeight * 0.85);
            switch (e.Key)
            {
                case Key.Up:
                    ty += step; scrolled = true; Apply(); e.Handled = true; break;
                case Key.Down:
                    ty -= step; scrolled = true; Apply(); e.Handled = true; break;
                case Key.PageUp:
                    ty += page; scrolled = true; Apply(); e.Handled = true; break;
                case Key.PageDown:
                    ty -= page; scrolled = true; Apply(); e.Handled = true; break;
                case Key.Home:
                    {
                        Rect r = ComputeImageRect();
                        if (!r.IsEmpty) ty = -r.Y * z;
                        scrolled = false; Apply(); e.Handled = true; break;
                    }
                case Key.End:
                    {
                        Rect r = ComputeImageRect();
                        if (!r.IsEmpty) ty = ActualHeight - (r.Y + r.Height) * z;
                        scrolled = true; Apply(); e.Handled = true; break;
                    }
            }
        }

        void OnDown(object sender, MouseButtonEventArgs e)
        {
            Focus();
            if (Annotating) return;
            if (e.ClickCount == 2)
            {
                if (z > MinZoom() + 0.01) ZoomReset();
                else ZoomAt(e.GetPosition(this), 2.5);
                return;
            }
            if (!CanScrollX() && !CanScrollY()) return;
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
            scrolled = true;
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
