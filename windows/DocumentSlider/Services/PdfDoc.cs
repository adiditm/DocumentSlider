using System;
using System.IO;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Media.Imaging;
using Windows.Data.Pdf;
using Windows.Storage;
using Windows.Storage.Streams;

namespace DocumentSlider
{
    /// <summary>PDF rendering through the Windows built-in PDF engine (Windows.Data.Pdf).</summary>
    public static class PdfDoc
    {
        static readonly SemaphoreSlim Gate = new SemaphoreSlim(2);

        public static async Task<PdfDocument> OpenAsync(string path)
        {
            byte[] bytes = await File.ReadAllBytesAsync(path).ConfigureAwait(false);
            var ms = new InMemoryRandomAccessStream();
            using (var writer = new DataWriter(ms.GetOutputStreamAt(0)))
            {
                writer.WriteBytes(bytes);
                await writer.StoreAsync().AsTask().ConfigureAwait(false);
                writer.DetachStream();
            }
            ms.Seek(0);
            return await PdfDocument.LoadFromStreamAsync(ms).AsTask().ConfigureAwait(false);
        }

        static readonly object CacheLock = new object();
        static string cachedPath;
        static Task<PdfDocument> cachedOpen;

        /// <summary>Like OpenAsync, but keeps the last document open so stepping through its pages is instant.</summary>
        public static Task<PdfDocument> OpenCachedAsync(string path)
        {
            lock (CacheLock)
            {
                if (cachedOpen != null && string.Equals(cachedPath, path, StringComparison.OrdinalIgnoreCase) && !cachedOpen.IsFaulted)
                    return cachedOpen;
                cachedPath = path;
                cachedOpen = OpenAsync(path);
                return cachedOpen;
            }
        }

        public static void InvalidateCache(string path = null)
        {
            lock (CacheLock)
            {
                if (path == null || string.Equals(cachedPath, path, StringComparison.OrdinalIgnoreCase))
                {
                    cachedPath = null;
                    cachedOpen = null;
                }
            }
        }

        /// <summary>Page height / width of every page.</summary>
        public static double[] Ratios(PdfDocument doc)
        {
            var r = new double[doc.PageCount];
            for (uint i = 0; i < doc.PageCount; i++)
            {
                try
                {
                    using (var p = doc.GetPage(i))
                    {
                        var s = p.Size;
                        r[i] = s.Width > 0 ? s.Height / s.Width : 1.414;
                    }
                }
                catch { r[i] = 1.414; }
            }
            return r;
        }

        /// <summary>Renders a page about <paramref name="widthPx"/> pixels wide (longest edge capped at <paramref name="maxEdge"/>).</summary>
        public static async Task<BitmapSource> RenderAsync(PdfDocument doc, uint index, int widthPx, int maxEdge = 4096)
        {
            await Gate.WaitAsync().ConfigureAwait(false);
            try
            {
                byte[] bytes;
                using (var page = doc.GetPage(index))
                {
                    var s = page.Size;
                    double w = Math.Max(16, widthPx);
                    double h = w * s.Height / Math.Max(1, s.Width);
                    if (h > maxEdge) { w = w * maxEdge / h; h = maxEdge; }
                    if (w > maxEdge) { h = h * maxEdge / w; w = maxEdge; }
                    var opt = new PdfPageRenderOptions
                    {
                        DestinationWidth = (uint)Math.Max(1, Math.Round(w)),
                        DestinationHeight = (uint)Math.Max(1, Math.Round(h)),
                        BackgroundColor = Windows.UI.Color.FromArgb(255, 255, 255, 255)
                    };
                    using (var ms = new InMemoryRandomAccessStream())
                    {
                        await page.RenderToStreamAsync(ms, opt).AsTask().ConfigureAwait(false);
                        ms.Seek(0);
                        bytes = new byte[ms.Size];
                        using (var reader = new DataReader(ms))
                        {
                            await reader.LoadAsync((uint)ms.Size).AsTask().ConfigureAwait(false);
                            reader.ReadBytes(bytes);
                        }
                    }
                }
                var bi = new BitmapImage();
                bi.BeginInit();
                bi.CacheOption = BitmapCacheOption.OnLoad;
                bi.StreamSource = new MemoryStream(bytes);
                bi.EndInit();
                bi.Freeze();
                return bi;
            }
            finally
            {
                Gate.Release();
            }
        }
    }
}
