using System;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace DocumentSlider
{
    /// <summary>Image viewer: fit to window, wheel / double-click zoom at the cursor, drag to pan.</summary>
    public sealed class ImageDocView : DocViewBase
    {
        readonly Image img = new Image { Stretch = Stretch.Uniform, HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch };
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
        readonly MatrixTransform tf = new MatrixTransform();
        double z = 1, tx, ty;
        bool released, dragging;
        Point dragFrom;
        double dragTx, dragTy;

        public override bool CanSwipe => z <= 1.01;

        public ImageDocView()
        {
            ClipToBounds = true;
            Background = Brushes.Transparent;
            Focusable = true;
            RenderOptions.SetBitmapScalingMode(img, BitmapScalingMode.HighQuality);
            img.RenderTransform = tf;
            Children.Add(img);
            Children.Add(msg);
            SizeChanged += (s, e) => Apply();
            MouseWheel += OnWheel;
            MouseLeftButtonDown += OnDown;
            MouseMove += OnMove;
            MouseLeftButtonUp += (s, e) => EndDrag();
            LostMouseCapture += (s, e) => dragging = false;
        }

        public override async void Open(MediaItem item)
        {
            msg.Text = "Memuat…";
            try
            {
                var bmp = await Task.Run(() => ImageLoader.LoadForView(item.Path));
                if (released) return;
                img.Source = bmp;
                msg.Visibility = Visibility.Collapsed;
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
        }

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
            double nz = Math.Max(1, Math.Min(24, z * factor));
            double k = nz / z;
            tx = c.X - (c.X - tx) * k;
            ty = c.Y - (c.Y - ty) * k;
            z = nz;
            Apply();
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
            if (e.ClickCount == 2)
            {
                if (z > 1.01) { z = 1; tx = ty = 0; Apply(); }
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
