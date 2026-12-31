using System;
using System.IO;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>Decodes images off the UI thread, honours EXIF orientation, caps absurdly large sizes.</summary>
    public static class ImageLoader
    {
        const int MaxViewEdge = 8192;

        /// <summary>Thumbnail whose shorter side is about <paramref name="size"/> px.</summary>
        public static BitmapSource LoadThumb(string path, int size)
        {
            return Load(path, size, true);
        }

        /// <summary>Full-quality image for the viewer (very large images are down-sampled to 8192 px).</summary>
        public static BitmapSource LoadForView(string path)
        {
            return Load(path, MaxViewEdge, false);
        }

        /// <summary>Full image (EXIF-oriented) whose longer edge is at most <paramref name="maxEdge"/> px.</summary>
        public static BitmapSource LoadLimited(string path, int maxEdge)
        {
            return Load(path, maxEdge, false);
        }

        /// <summary>Full-resolution image with EXIF orientation applied (used before permanent disk rotation).</summary>
        public static BitmapSource LoadFullOriented(string path)
        {
            return Load(path, int.MaxValue, false);
        }

        static BitmapSource Load(string path, int limit, bool shorterSide)
        {
            int w, h, orient;
            using (var fs = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite))
            {
                var dec = BitmapDecoder.Create(fs, BitmapCreateOptions.IgnoreColorProfile | BitmapCreateOptions.DelayCreation,
                    BitmapCacheOption.None);
                var f = dec.Frames[0];
                w = f.PixelWidth;
                h = f.PixelHeight;
                orient = Orientation(f);
            }

            using (var fs = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite))
            {
                var bi = new BitmapImage();
                bi.BeginInit();
                bi.CacheOption = BitmapCacheOption.OnLoad;
                bi.CreateOptions = BitmapCreateOptions.IgnoreColorProfile;
                bi.StreamSource = fs;
                if (shorterSide)
                {
                    if (Math.Min(w, h) > limit)
                    {
                        if (w <= h) bi.DecodePixelWidth = limit;
                        else bi.DecodePixelHeight = limit;
                    }
                }
                else if (Math.Max(w, h) > limit)
                {
                    if (w >= h) bi.DecodePixelWidth = limit;
                    else bi.DecodePixelHeight = limit;
                }
                bi.EndInit();
                bi.Freeze();
                return ApplyOrientation(bi, orient);
            }
        }

        static int Orientation(BitmapFrame f)
        {
            try
            {
                if (f.Metadata is BitmapMetadata m)
                {
                    object o = null;
                    try { o = m.GetQuery("System.Photo.Orientation"); } catch { }
                    if (o == null) { try { o = m.GetQuery("/app1/ifd/{ushort=274}"); } catch { } }
                    if (o is ushort u && u >= 1 && u <= 8) return u;
                }
            }
            catch { }
            return 1;
        }

        static BitmapSource ApplyOrientation(BitmapSource src, int o)
        {
            Transform t;
            switch (o)
            {
                case 2: t = new ScaleTransform(-1, 1); break;
                case 3: t = new RotateTransform(180); break;
                case 4: t = new ScaleTransform(1, -1); break;
                case 5: t = new TransformGroup { Children = { new ScaleTransform(-1, 1), new RotateTransform(270) } }; break;
                case 6: t = new RotateTransform(90); break;
                case 7: t = new TransformGroup { Children = { new ScaleTransform(-1, 1), new RotateTransform(90) } }; break;
                case 8: t = new RotateTransform(270); break;
                default: return src;
            }
            try
            {
                var tb = new TransformedBitmap(src, t);
                tb.Freeze();
                return tb;
            }
            catch
            {
                return src;
            }
        }
    }
}
