using System;
using System.Collections.Concurrent;
using System.Globalization;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DocumentSlider
{
    /// <summary>Thumbnails for the grid: image decode, first PDF page, or a generated tile for Word files.</summary>
    public static class Thumbs
    {
        public const int Size = 256;
        static readonly SemaphoreSlim Gate = new SemaphoreSlim(3);
        static readonly ConcurrentDictionary<string, ImageSource> Cache = new ConcurrentDictionary<string, ImageSource>();

        /// <summary>Drops cached thumbnail(s) for <paramref name="path"/> after rotating on disk.</summary>
        public static void Invalidate(string path)
        {
            if (string.IsNullOrEmpty(path)) return;
            string prefix = path + "|";
            foreach (var k in Cache.Keys)
            {
                if (k.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) Cache.TryRemove(k, out _);
            }
        }

        /// <summary>Call from the UI thread.</summary>
        public static async Task<ImageSource> LoadAsync(MediaItem it)
        {
            string key = it.Path + "|" + it.Modified.Ticks;
            if (Cache.TryGetValue(key, out var hit)) return hit;
            await Gate.WaitAsync();
            ImageSource r;
            try
            {
                if (!it.Exists) r = Tile("?", Color.FromRgb(0x9E, 0x9E, 0x9E));
                else if (it.Kind == Kinds.Image) r = await Task.Run(() => (ImageSource)ImageLoader.LoadThumb(it.Path, Size));
                else if (it.Kind == Kinds.Pdf) r = await PdfThumb(it.Path);
                else r = Tile(it.Extension == ".docx" ? "DOCX" : "DOC", Color.FromRgb(0x1E, 0x5F, 0xBF));
            }
            catch
            {
                r = Tile("!", Color.FromRgb(0xB0, 0x3A, 0x2E));
            }
            finally
            {
                Gate.Release();
            }
            if (Cache.Count > 1500) Cache.Clear();
            Cache[key] = r;
            return r;
        }

        static async Task<ImageSource> PdfThumb(string path)
        {
            var doc = await PdfDoc.OpenAsync(path);
            return await PdfDoc.RenderAsync(doc, 0, Size);
        }

        /// <summary>Flat coloured tile with a label (UI thread).</summary>
        static ImageSource Tile(string text, Color bg)
        {
            var dv = new DrawingVisual();
            using (var dc = dv.RenderOpen())
            {
                dc.DrawRectangle(new SolidColorBrush(bg), null, new Rect(0, 0, Size, Size));
                var ft = new FormattedText(text, CultureInfo.InvariantCulture, FlowDirection.LeftToRight,
                    new Typeface("Segoe UI Semibold"), Size * (text.Length > 3 ? 0.24 : 0.32), Brushes.White, 1.0);
                dc.DrawText(ft, new Point((Size - ft.Width) / 2, (Size - ft.Height) / 2));
            }
            var rtb = new RenderTargetBitmap(Size, Size, 96, 96, PixelFormats.Pbgra32);
            rtb.Render(dv);
            rtb.Freeze();
            return rtb;
        }
    }
}
