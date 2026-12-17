using System;
using System.Globalization;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>
    /// Interactive 4-corner / 4-edge document cropper with a live magnifier loupe.
    /// Drag a corner to move it, drag an edge handle to move that edge, drag inside the frame to move it as a whole.
    /// Corners are kept normalized (0..1) in the order top-left, top-right, bottom-right, bottom-left.
    /// </summary>
    public sealed class DocumentCropControl : FrameworkElement
    {
        const double MinSpan = 0.08;
        const double CornerR = 11, EdgeR = 8, HitCorner = 20, HitEdge = 16;
        const double LoupeD = 140, LoupeMag = 3;
        const int None = -1, MoveAll = 8;

        static readonly Brush Dim = Freeze(new SolidColorBrush(Color.FromArgb(0xA0, 0x00, 0x00, 0x00)));
        static readonly Brush TealBrush = Freeze(new SolidColorBrush(Color.FromRgb(0x0D, 0x94, 0x88)));
        static readonly Pen QuadPen = new Pen(TealBrush, 2.2);
        static readonly Pen HandlePen = new Pen(TealBrush, 2.5);
        static readonly Pen LoupePen = new Pen(Brushes.White, 3);
        static readonly Pen CrossPen = new Pen(Freeze(new SolidColorBrush(Color.FromRgb(0xEF, 0x44, 0x44))), 1.4);
        static readonly Pen GridPen = new Pen(Freeze(new SolidColorBrush(Color.FromArgb(0x70, 0xFF, 0xFF, 0xFF))), 1);

        readonly double[] q = { 0, 0, 1, 0, 1, 1, 0, 1 };
        BitmapSource bmp;
        Rect imgRect = Rect.Empty;
        int active = None;
        Point lastPos;
        double[] startQ = new double[8];

        public event Action Changed;

        static DocumentCropControl()
        {
            QuadPen.Freeze();
            HandlePen.Freeze();
            LoupePen.Freeze();
            CrossPen.Freeze();
            GridPen.Freeze();
        }

        static T Freeze<T>(T f) where T : Freezable
        {
            f.Freeze();
            return f;
        }

        public DocumentCropControl()
        {
            ClipToBounds = true;
            Focusable = true;
            SnapsToDevicePixels = true;
            RenderOptions.SetBitmapScalingMode(this, BitmapScalingMode.HighQuality);
        }

        public bool HasImage => bmp != null;

        public void SetBitmap(BitmapSource b)
        {
            bmp = b;
            active = None;
            SelectFull();
        }

        /// <summary>Selects the whole picture (full frame).</summary>
        public void SelectFull()
        {
            double m = 0.0;
            Set(0, m, m); Set(1, 1 - m, m); Set(2, 1 - m, 1 - m); Set(3, m, 1 - m);
            InvalidateVisual();
            Changed?.Invoke();
        }

        /// <summary>Normalized corners TL, TR, BR, BL.</summary>
        public Point[] GetCorners()
        {
            var r = new Point[4];
            for (int i = 0; i < 4; i++) r[i] = new Point(q[i * 2], q[i * 2 + 1]);
            return r;
        }

        void Set(int i, double x, double y)
        {
            q[i * 2] = x;
            q[i * 2 + 1] = y;
        }

        // ------------------------------------------------------------------ geometry

        void UpdateImageRect()
        {
            double vw = ActualWidth, vh = ActualHeight;
            if (bmp == null || vw < 4 || vh < 4 || bmp.PixelWidth <= 0 || bmp.PixelHeight <= 0)
            {
                imgRect = Rect.Empty;
                return;
            }
            const double pad = 26;
            double aw = Math.Max(10, vw - 2 * pad), ah = Math.Max(10, vh - 2 * pad);
            double s = Math.Min(aw / bmp.PixelWidth, ah / bmp.PixelHeight);
            double w = bmp.PixelWidth * s, h = bmp.PixelHeight * s;
            imgRect = new Rect((vw - w) / 2, (vh - h) / 2, w, h);
        }

        Point ToView(double nx, double ny) => new Point(imgRect.X + nx * imgRect.Width, imgRect.Y + ny * imgRect.Height);
        Point Corner(int i) => ToView(q[i * 2], q[i * 2 + 1]);

        Point EdgeMid(int edge)
        {
            int a = edge - 4, b = (a + 1) % 4;
            return ToView((q[a * 2] + q[b * 2]) / 2, (q[a * 2 + 1] + q[b * 2 + 1]) / 2);
        }

        static bool IsValidQuad(double[] p)
        {
            double sign = 0;
            for (int i = 0; i < 4; i++)
            {
                int j = (i + 1) % 4, k = (i + 2) % 4;
                double cr = (p[j * 2] - p[i * 2]) * (p[k * 2 + 1] - p[j * 2 + 1]) - (p[j * 2 + 1] - p[i * 2 + 1]) * (p[k * 2] - p[j * 2]);
                if (Math.Abs(cr) < 1e-5) return false;
                if (sign == 0) sign = Math.Sign(cr);
                else if (Math.Sign(cr) != sign) return false;
            }
            // minimum size on each side
            for (int i = 0; i < 4; i++)
            {
                int j = (i + 1) % 4;
                double dx = p[j * 2] - p[i * 2], dy = p[j * 2 + 1] - p[i * 2 + 1];
                if (Math.Sqrt(dx * dx + dy * dy) < MinSpan) return false;
            }
            return true;
        }

        static bool PointInQuad(Point pt, Point[] v)
        {
            bool inside = false;
            for (int i = 0, j = 3; i < 4; j = i++)
            {
                if ((v[i].Y > pt.Y) != (v[j].Y > pt.Y) &&
                    pt.X < (v[j].X - v[i].X) * (pt.Y - v[i].Y) / (v[j].Y - v[i].Y) + v[i].X)
                    inside = !inside;
            }
            return inside;
        }

        int FindHandle(Point p)
        {
            int best = None;
            double bd = HitCorner * HitCorner;
            for (int i = 0; i < 4; i++)
            {
                Point c = Corner(i);
                double d = (p.X - c.X) * (p.X - c.X) + (p.Y - c.Y) * (p.Y - c.Y);
                if (d <= bd) { bd = d; best = i; }
            }
            if (best != None) return best;
            bd = HitEdge * HitEdge;
            for (int e = 4; e < 8; e++)
            {
                Point m = EdgeMid(e);
                double d = (p.X - m.X) * (p.X - m.X) + (p.Y - m.Y) * (p.Y - m.Y);
                if (d <= bd) { bd = d; best = e; }
            }
            if (best != None) return best;
            return PointInQuad(p, new[] { Corner(0), Corner(1), Corner(2), Corner(3) }) ? MoveAll : None;
        }

        // ------------------------------------------------------------------ input

        protected override void OnMouseLeftButtonDown(MouseButtonEventArgs e)
        {
            base.OnMouseLeftButtonDown(e);
            if (bmp == null || imgRect.IsEmpty) return;
            Focus();
            lastPos = e.GetPosition(this);
            active = FindHandle(lastPos);
            if (active != None)
            {
                startQ = (double[])q.Clone();
                CaptureMouse();
                InvalidateVisual();
                e.Handled = true;
            }
        }

        protected override void OnMouseMove(MouseEventArgs e)
        {
            base.OnMouseMove(e);
            if (bmp == null || imgRect.IsEmpty) return;
            Point p = e.GetPosition(this);
            if (active == None)
            {
                int h = FindHandle(p);
                Cursor = h == MoveAll ? Cursors.SizeAll : h != None ? Cursors.Hand : Cursors.Arrow;
                return;
            }

            var trial = (double[])startQ.Clone();

            if (active < 4)
            {
                trial[active * 2] = Clamp01((p.X - imgRect.X) / imgRect.Width);
                trial[active * 2 + 1] = Clamp01((p.Y - imgRect.Y) / imgRect.Height);
            }
            else
            {
                double ndx = (p.X - lastPos.X) / imgRect.Width;
                double ndy = (p.Y - lastPos.Y) / imgRect.Height;
                int[] idx;
                if (active == MoveAll) idx = new[] { 0, 1, 2, 3 };
                else { int a = active - 4; idx = new[] { a, (a + 1) % 4 }; }
                double minX = double.MaxValue, maxX = double.MinValue, minY = double.MaxValue, maxY = double.MinValue;
                foreach (int i in idx)
                {
                    minX = Math.Min(minX, startQ[i * 2]); maxX = Math.Max(maxX, startQ[i * 2]);
                    minY = Math.Min(minY, startQ[i * 2 + 1]); maxY = Math.Max(maxY, startQ[i * 2 + 1]);
                }
                ndx = Math.Max(-minX, Math.Min(1 - maxX, ndx));
                ndy = Math.Max(-minY, Math.Min(1 - maxY, ndy));
                foreach (int i in idx)
                {
                    trial[i * 2] += ndx;
                    trial[i * 2 + 1] += ndy;
                }
            }

            if (IsValidQuad(trial))
            {
                bool moved = false;
                for (int i = 0; i < 8; i++)
                {
                    if (Math.Abs(q[i] - trial[i]) > 1e-9) moved = true;
                    q[i] = trial[i];
                }
                if (moved) Changed?.Invoke();
            }
            InvalidateVisual();
        }

        protected override void OnMouseLeftButtonUp(MouseButtonEventArgs e)
        {
            base.OnMouseLeftButtonUp(e);
            EndDrag();
        }

        protected override void OnLostMouseCapture(MouseEventArgs e)
        {
            base.OnLostMouseCapture(e);
            EndDrag();
        }

        void EndDrag()
        {
            if (active == None) return;
            active = None;
            if (IsMouseCaptured) ReleaseMouseCapture();
            InvalidateVisual();
        }

        static double Clamp01(double v) => v < 0 ? 0 : v > 1 ? 1 : v;

        protected override void OnRenderSizeChanged(SizeChangedInfo sizeInfo)
        {
            base.OnRenderSizeChanged(sizeInfo);
            InvalidateVisual();
        }

        // ------------------------------------------------------------------ rendering

        protected override void OnRender(DrawingContext dc)
        {
            dc.DrawRectangle(Brushes.Transparent, null, new Rect(0, 0, ActualWidth, ActualHeight));
            UpdateImageRect();
            if (bmp == null || imgRect.IsEmpty) return;

            dc.DrawImage(bmp, imgRect);

            var pts = new[] { Corner(0), Corner(1), Corner(2), Corner(3) };
            var quad = new PathGeometry();
            var fig = new PathFigure { StartPoint = pts[0], IsClosed = true, IsFilled = true };
            fig.Segments.Add(new PolyLineSegment(new[] { pts[1], pts[2], pts[3] }, true));
            quad.Figures.Add(fig);

            // darken everything outside of the crop frame
            var outside = new CombinedGeometry(GeometryCombineMode.Exclude, new RectangleGeometry(imgRect), quad);
            dc.DrawGeometry(Dim, null, outside);
            dc.DrawGeometry(null, QuadPen, quad);

            // rule-of-thirds helper lines inside the frame
            for (int k = 1; k <= 2; k++)
            {
                double t = k / 3.0;
                dc.DrawLine(GridPen, Lerp(pts[0], pts[1], t), Lerp(pts[3], pts[2], t));
                dc.DrawLine(GridPen, Lerp(pts[0], pts[3], t), Lerp(pts[1], pts[2], t));
            }

            for (int e = 4; e < 8; e++)
                dc.DrawEllipse(Brushes.White, HandlePen, EdgeMid(e), EdgeR, EdgeR);
            for (int c = 0; c < 4; c++)
            {
                double r = c == active ? CornerR * 1.2 : CornerR;
                dc.DrawEllipse(Brushes.White, HandlePen, pts[c], r, r);
            }

            if (active >= 0 && active <= 7) DrawLoupe(dc);
        }

        static Point Lerp(Point a, Point b, double t) => new Point(a.X + (b.X - a.X) * t, a.Y + (b.Y - a.Y) * t);

        void DrawLoupe(DrawingContext dc)
        {
            Point h = active < 4 ? Corner(active) : EdgeMid(active);
            double r = LoupeD / 2;
            const double gap = 26;
            Point[] spots =
            {
                new Point(h.X - r - gap, h.Y - r - gap),
                new Point(h.X + r + gap, h.Y - r - gap),
                new Point(h.X - r - gap, h.Y + r + gap),
                new Point(h.X + r + gap, h.Y + r + gap)
            };
            Point c = spots[0];
            foreach (var s in spots)
            {
                if (s.X - r >= 0 && s.Y - r >= 0 && s.X + r <= ActualWidth && s.Y + r <= ActualHeight) { c = s; break; }
            }
            c.X = Math.Max(r, Math.Min(ActualWidth - r, c.X));
            c.Y = Math.Max(r, Math.Min(ActualHeight - r, c.Y));

            double nx = (h.X - imgRect.X) / imgRect.Width, ny = (h.Y - imgRect.Y) / imgRect.Height;
            double vw = LoupeD / LoupeMag / imgRect.Width, vh = LoupeD / LoupeMag / imgRect.Height;

            var circle = new EllipseGeometry(c, r, r);
            dc.DrawGeometry(Brushes.Black, null, circle);
            var brush = new ImageBrush(bmp)
            {
                Stretch = Stretch.Fill,
                ViewboxUnits = BrushMappingMode.RelativeToBoundingBox,
                Viewbox = new Rect(nx - vw / 2, ny - vh / 2, vw, vh),
                TileMode = TileMode.None
            };
            RenderOptions.SetBitmapScalingMode(brush, BitmapScalingMode.HighQuality);
            dc.DrawEllipse(brush, LoupePen, c, r, r);
            double arm = 12;
            dc.DrawLine(CrossPen, new Point(c.X - arm, c.Y), new Point(c.X + arm, c.Y));
            dc.DrawLine(CrossPen, new Point(c.X, c.Y - arm), new Point(c.X, c.Y + arm));
        }
    }
}
