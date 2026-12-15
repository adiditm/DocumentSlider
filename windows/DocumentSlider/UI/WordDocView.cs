using System;
using System.IO;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;

namespace DocumentSlider
{
    /// <summary>Word viewer: the document is converted to HTML and shown in WebView2 (Edge engine).</summary>
    public sealed class WordDocView : DocViewBase
    {
        const string KeyScript =
            "document.addEventListener('keydown',function(e){" +
            "if(e.ctrlKey||e.altKey||e.metaKey)return;" +
            "if(e.key==='ArrowLeft'||e.key==='ArrowRight'||e.key==='Escape'||e.key==='F11'){" +
            "e.preventDefault();window.chrome.webview.postMessage(e.key);}});";

        readonly TextBlock msg = new TextBlock
        {
            Foreground = Brushes.Gainsboro,
            FontSize = 15,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
            TextAlignment = TextAlignment.Center,
            TextWrapping = TextWrapping.Wrap,
            MaxWidth = 560
        };
        WebView2 web;
        string tempFile;
        bool released;

        public override bool CanSwipe => false; // the page scrolls / zooms by itself

        public WordDocView()
        {
            Background = new SolidColorBrush(Color.FromRgb(0xE9, 0xEC, 0xEF));
            Children.Add(msg);
        }

        public override async void Open(MediaItem item)
        {
            msg.Text = "Memuat dokumen…";
            try
            {
                string html = await Task.Run(() => WordConverter.ToHtml(item.Path));
                if (released) return;

                // NavigateToString is limited to ~2 MB; documents with pictures can be larger => use a temp file
                string dir = Path.Combine(Path.GetTempPath(), "DocumentSlider");
                Directory.CreateDirectory(dir);
                tempFile = Path.Combine(dir, "view_" + Guid.NewGuid().ToString("N") + ".html");
                await Task.Run(() => File.WriteAllText(tempFile, html, new System.Text.UTF8Encoding(false)));
                if (released) { TryDelete(); return; }

                web = new WebView2
                {
                    CreationProperties = new CoreWebView2CreationProperties
                    {
                        UserDataFolder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "DocumentSlider", "WebView2")
                    },
                    DefaultBackgroundColor = System.Drawing.Color.FromArgb(0xE9, 0xEC, 0xEF),
                    Visibility = Visibility.Hidden
                };
                Children.Add(web);
                await web.EnsureCoreWebView2Async();
                if (released) return;
                var core = web.CoreWebView2;
                core.Settings.IsStatusBarEnabled = false;
                core.Settings.AreDevToolsEnabled = false;
                core.Settings.IsZoomControlEnabled = true;
                await core.AddScriptToExecuteOnDocumentCreatedAsync(KeyScript);
                core.WebMessageReceived += (s, e) =>
                {
                    try { RaiseKey(e.TryGetWebMessageAsString()); } catch { }
                };
                core.NavigationCompleted += (s, e) =>
                {
                    if (released) return;
                    web.Visibility = Visibility.Visible;
                    msg.Visibility = Visibility.Collapsed;
                    web.Focus();
                };
                core.Navigate(new Uri(tempFile).AbsoluteUri);
            }
            catch (Exception ex)
            {
                if (released) return;
                msg.Visibility = Visibility.Visible;
                msg.Text = ex is WebView2RuntimeNotFoundException
                    ? "Untuk menampilkan dokumen Word diperlukan \"Microsoft Edge WebView2 Runtime\" (bawaan Windows 11).\n"
                      + "Pasang dari microsoft.com/edge/webview2 lalu coba lagi."
                    : "Tidak dapat menampilkan dokumen ini.\n" + ex.Message;
            }
        }

        public override void ZoomBy(double factor)
        {
            if (web?.CoreWebView2 != null) web.ZoomFactor = Math.Max(0.25, Math.Min(5, web.ZoomFactor * factor));
        }

        public override void ZoomReset()
        {
            if (web?.CoreWebView2 != null) web.ZoomFactor = 1;
        }

        public override void Release()
        {
            released = true;
            try
            {
                if (web != null)
                {
                    Children.Remove(web);
                    web.Dispose();
                    web = null;
                }
            }
            catch { }
            TryDelete();
        }

        void TryDelete()
        {
            try { if (tempFile != null && File.Exists(tempFile)) File.Delete(tempFile); } catch { }
        }
    }
}
