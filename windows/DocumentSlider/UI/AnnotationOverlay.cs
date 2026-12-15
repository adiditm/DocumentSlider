using System;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;

namespace DocumentSlider
{
    /// <summary>
    /// Transparent overlay rendering persisted freehand strokes and capturing mouse/stylus/touch ink when IsAnnotating is true.
    /// Does not swallow MouseWheel so zoom and scroll continue working.
    /// </summary>
    public sealed class AnnotationOverlay : FrameworkElement
    {
        bool isAnnotating;
        AnnotationStroke activeStroke;
        Point lastScreenPt;
        bool drawing;

        public string DocKey { get; private set; }
        public int PageIndex { get; private set; }
        public Color PenColor { get; set; } = Color.FromRgb(0xE5, 0x39, 0x35);
        public double PenWidth { get; set; } = 0.007;
        public Func<Rect> GetContentRect { get; set; }

        public event Action<int> StrokeAdded;

        public bool IsAnnotating
        {
            get => isAnnotating;
            set
            {
                if (isAnnotating == value) return;
                isAnnotating = value;
                IsHitTestVisible = value;
                Cursor = value ? Cursors.Cross : Cursors.Arrow;
                if (!value) CancelActive();
                InvalidateVisual();
            }
        }

        public AnnotationOverlay()
        {
            IsHitTestVisible = false;
            ClipToBounds = false;
        }

        public void Bind(string docKey, int pageIndex)
        {
            DocKey = docKey;
            PageIndex = pageIndex;
            CancelActive();
            InvalidateVisual();
        }

        public void Refresh() => InvalidateVisual();

        public bool Undo()
        {
            if (string.IsNullOrEmpty(DocKey) || !AnnotationStore.Instance.Undo(DocKey, PageIndex)) return false;
            InvalidateVisual();
            return true;
        }

        public bool Clear()
        {
            if (string.IsNullOrEmpty(DocKey) || !AnnotationStore.Instance.Clear(DocKey, PageIndex)) return false;
            CancelActive();
            InvalidateVisual();
            return true;
        }

        public bool HasStrokes() => !string.IsNullOrEmpty(DocKey) && AnnotationStore.Instance.HasStrokes(DocKey, PageIndex);

        Rect ContentBox()
        {
            if (GetContentRect != null) return GetContentRect();
            return new Rect(0, 0, ActualWidth, ActualHeight);
        }

        protected override void OnRender(DrawingContext dc)
        {
            if (isAnnotating && ActualWidth > 0 && ActualHeight > 0)
            {
                dc.DrawRectangle(Brushes.Transparent, null, new Rect(0, 0, ActualWidth, ActualHeight));
            }
            Rect box = ContentBox();
            if (box.Width < 1 || box.Height < 1) return;

            var list = string.IsNullOrEmpty(DocKey) ? null : AnnotationStore.Instance.GetStrokes(DocKey, PageIndex);
            if ((list == null || list.Count == 0) && activeStroke == null) return;

            dc.PushClip(new RectangleGeometry(box));
            if (list != null)
            {
                for (int i = 0; i < list.Count; i++) DrawStroke(dc, list[i], box);
            }
            if (activeStroke != null) DrawStroke(dc, activeStroke, box);
            dc.Pop();
        }

        static void DrawStroke(DrawingContext dc, AnnotationStroke s, Rect box)
        {
            if (s == null || s.P == null || s.P.Count == 0) return;
            Color col = AnnotationStore.ParseColor(s.C);
            var brush = new SolidColorBrush(col);
            brush.Freeze();
            double pxW = Math.Max(1.5, s.W * Math.Min(box.Width, box.Height));

            if (s.P.Count == 1)
            {
                var pt = new Point(box.X + s.P[0][0] * box.Width, box.Y + s.P[0][1] * box.Height);
                dc.DrawEllipse(brush, null, pt, pxW * 0.5, pxW * 0.5);
                return;
            }

            var pen = new Pen(brush, pxW)
            {
                StartLineCap = PenLineCap.Round,
                EndLineCap = PenLineCap.Round,
                LineJoin = PenLineJoin.Round
            };
            pen.Freeze();

            var geo = new StreamGeometry();
            using (var ctx = geo.Open())
            {
                Point prev = new Point(box.X + s.P[0][0] * box.Width, box.Y + s.P[0][1] * box.Height);
                ctx.BeginFigure(prev, false, false);
                for (int i = 1; i < s.P.Count; i++)
                {
                    Point cur = new Point(box.X + s.P[i][0] * box.Width, box.Y + s.P[i][1] * box.Height);
                    Point mid = new Point((prev.X + cur.X) * 0.5, (prev.Y + cur.Y) * 0.5);
                    ctx.QuadraticBezierTo(prev, mid, true, false);
                    prev = cur;
                }
                ctx.LineTo(prev, true, false);
            }
            geo.Freeze();
            dc.DrawGeometry(null, pen, geo);
        }

        bool TryNormalize(Point p, Rect box, bool checkBounds, out double[] norm)
        {
            norm = null;
            if (box.Width < 1 || box.Height < 1) return false;
            double nx = (p.X - box.X) / box.Width;
            double ny = (p.Y - box.Y) / box.Height;
            if (checkBounds && (nx < -0.02 || nx > 1.02 || ny < -0.02 || ny > 1.02)) return false;
            nx = Math.Max(0, Math.Min(1, nx));
            ny = Math.Max(0, Math.Min(1, ny));
            norm = new[] { Math.Round(nx, 5), Math.Round(ny, 5) };
            return true;
        }

        void CancelActive()
        {
            drawing = false;
            activeStroke = null;
            if (IsMouseCaptured) ReleaseMouseCapture();
        }

        void CommitActive()
        {
            if (activeStroke != null && activeStroke.P.Count > 0 && !string.IsNullOrEmpty(DocKey))
            {
                AnnotationStore.Instance.AddStroke(DocKey, PageIndex, activeStroke);
                StrokeAdded?.Invoke(PageIndex);
            }
            CancelActive();
            InvalidateVisual();
        }

        protected override void OnMouseLeftButtonDown(MouseButtonEventArgs e)
        {
            if (!isAnnotating) return;
            Rect box = ContentBox();
            Point p = e.GetPosition(this);
            if (!TryNormalize(p, box, true, out var norm)) return;

            activeStroke = new AnnotationStroke
            {
                C = AnnotationStore.ToHex(PenColor),
                W = PenWidth
            };
            activeStroke.P.Add(norm);
            drawing = true;
            lastScreenPt = p;
            CaptureMouse();
            e.Handled = true;
            InvalidateVisual();
        }

        protected override void OnMouseMove(MouseEventArgs e)
        {
            if (!isAnnotating || !drawing || activeStroke == null) return;
            Point p = e.GetPosition(this);
            double dx = p.X - lastScreenPt.X, dy = p.Y - lastScreenPt.Y;
            if (dx * dx + dy * dy < 4) return;
            if (TryNormalize(p, ContentBox(), false, out var norm))
            {
                activeStroke.P.Add(norm);
                lastScreenPt = p;
                InvalidateVisual();
            }
            e.Handled = true;
        }

        protected override void OnMouseLeftButtonUp(MouseButtonEventArgs e)
        {
            if (!isAnnotating || !drawing) return;
            Point p = e.GetPosition(this);
            if (activeStroke != null && TryNormalize(p, ContentBox(), false, out var norm))
            {
                var last = activeStroke.P[activeStroke.P.Count - 1];
                if (Math.Abs(last[0] - norm[0]) > 1e-4 || Math.Abs(last[1] - norm[1]) > 1e-4)
                    activeStroke.P.Add(norm);
            }
            CommitActive();
            e.Handled = true;
        }

        protected override void OnLostMouseCapture(MouseEventArgs e)
        {
            if (drawing) CommitActive();
        }
    }
}
