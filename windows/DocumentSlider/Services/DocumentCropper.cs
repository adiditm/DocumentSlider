using System;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>Perspective-correcting crop: warps the selected quadrilateral of a photo into an upright rectangle.</summary>
    public static class DocumentCropper
    {
        /// <param name="norm">Normalized corners TL, TR, BR, BL (0..1).</param>
        /// <param name="maxEdge">Longest output edge in pixels (never upscaled beyond the natural size).</param>
        public static BitmapSource Crop(BitmapSource src, Point[] norm, int maxEdge)
        {
            BitmapSource conv = src.Format == PixelFormats.Bgra32 ? src : new FormatConvertedBitmap(src, PixelFormats.Bgra32, null, 0);
            int sw = conv.PixelWidth, sh = conv.PixelHeight, sstride = sw * 4;
            var spx = new byte[sstride * sh];
            conv.CopyPixels(spx, sstride, 0);

            var p = new Point[4];
            for (int i = 0; i < 4; i++) p[i] = new Point(norm[i].X * sw, norm[i].Y * sh);

            double w = Math.Max(Dist(p[0], p[1]), Dist(p[3], p[2]));
            double h = Math.Max(Dist(p[0], p[3]), Dist(p[1], p[2]));
            double longest = Math.Max(w, h);
            if (longest > maxEdge)
            {
                double k = maxEdge / longest;
                w *= k;
                h *= k;
            }
            int ow = Math.Max(1, (int)Math.Round(w)), oh = Math.Max(1, (int)Math.Round(h));

            // unit square -> quad projective mapping (Heckbert)
            double x0 = p[0].X, y0 = p[0].Y, x1 = p[1].X, y1 = p[1].Y, x2 = p[2].X, y2 = p[2].Y, x3 = p[3].X, y3 = p[3].Y;
            double sx = x0 - x1 + x2 - x3, sy = y0 - y1 + y2 - y3;
            double a, b, c, d, e, f, g, hh;
            if (Math.Abs(sx) < 1e-9 && Math.Abs(sy) < 1e-9)
            {
                a = x1 - x0; b = x2 - x1; c = x0;
                d = y1 - y0; e = y2 - y1; f = y0;
                g = 0; hh = 0;
            }
            else
            {
                double dx1 = x1 - x2, dx2 = x3 - x2, dy1 = y1 - y2, dy2 = y3 - y2;
                double den = dx1 * dy2 - dx2 * dy1;
                g = (sx * dy2 - dx2 * sy) / den;
                hh = (dx1 * sy - sx * dy1) / den;
                a = x1 - x0 + g * x1; b = x3 - x0 + hh * x3; c = x0;
                d = y1 - y0 + g * y1; e = y3 - y0 + hh * y3; f = y0;
            }

            int ostride = ow * 4;
            var opx = new byte[ostride * oh];
            Parallel.For(0, oh, y =>
            {
                double v = (y + 0.5) / oh;
                int row = y * ostride;
                for (int x = 0; x < ow; x++)
                {
                    double u = (x + 0.5) / ow;
                    double den = g * u + hh * v + 1.0;
                    double fx = (a * u + b * v + c) / den - 0.5;
                    double fy = (d * u + e * v + f) / den - 0.5;
                    int ix = (int)Math.Floor(fx), iy = (int)Math.Floor(fy);
                    double tx = fx - ix, ty = fy - iy;
                    int xa = Clamp(ix, sw), xb = Clamp(ix + 1, sw), ya = Clamp(iy, sh), yb = Clamp(iy + 1, sh);
                    int i00 = ya * sstride + xa * 4, i10 = ya * sstride + xb * 4, i01 = yb * sstride + xa * 4, i11 = yb * sstride + xb * 4;
                    int o = row + x * 4;
                    for (int ch = 0; ch < 3; ch++)
                    {
                        double top = spx[i00 + ch] + (spx[i10 + ch] - spx[i00 + ch]) * tx;
                        double bot = spx[i01 + ch] + (spx[i11 + ch] - spx[i01 + ch]) * tx;
                        opx[o + ch] = (byte)Math.Max(0, Math.Min(255, top + (bot - top) * ty + 0.5));
                    }
                    opx[o + 3] = 255;
                }
            });

            var bs = BitmapSource.Create(ow, oh, 96, 96, PixelFormats.Bgra32, null, opx, ostride);
            var rgb = new FormatConvertedBitmap(bs, PixelFormats.Bgr24, null, 0);
            rgb.Freeze();
            return rgb;
        }

        static int Clamp(int v, int n) => v < 0 ? 0 : v >= n ? n - 1 : v;

        static double Dist(Point a, Point b)
        {
            double dx = a.X - b.X, dy = a.Y - b.Y;
            return Math.Sqrt(dx * dx + dy * dy);
        }
    }
}
