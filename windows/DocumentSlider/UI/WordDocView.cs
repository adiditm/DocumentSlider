using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Text.Json;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;

namespace DocumentSlider
{
    /// <summary>Word viewer: the document is converted to HTML and shown in WebView2 (Edge engine), with SVG freehand annotations.</summary>
    public sealed class WordDocView : DocViewBase
    {
        sealed class WebMsg
        {
            public string Type { get; set; }
            public string C { get; set; }
            public double W { get; set; }
            public List<double[]> P { get; set; }
        }

        const string KeyScript =
            "document.addEventListener('keydown',function(e){" +
            "if((e.ctrlKey||e.metaKey)&&!e.altKey&&(e.key==='z'||e.key==='Z')){" +
            "if(window.__dsAnn&&window.__dsAnn.isDrawing()){e.preventDefault();window.chrome.webview.postMessage('CtrlZ');}return;}" +
            "if(e.ctrlKey||e.altKey||e.metaKey)return;" +
            "if(e.key==='ArrowLeft'||e.key==='ArrowRight'||e.key==='Escape'||e.key==='F11'||e.key==='a'||e.key==='A'){" +
            "e.preventDefault();window.chrome.webview.postMessage(e.key.toUpperCase? (e.key==='a'||e.key==='A'?'A':e.key):e.key);}});";

        const string AnnScript =
            "window.addEventListener('DOMContentLoaded',function(){" +
            "if(window.__dsAnn||!document.body)return;" +
            "var NS='http://www.w3.org/2000/svg';" +
            "document.body.style.position='relative';" +
            "var svg=document.createElementNS(NS,'svg');" +
            "svg.id='__ds_ann';" +
            "svg.setAttribute('style','position:absolute;top:0;left:0;width:100%;height:100%;pointer-events:none;z-index:99999;overflow:visible');" +
            "document.body.appendChild(svg);" +
            "var strokes=[],drawMode=false,penColor='#FFE53935',penWidth=0.007,cur=null,curEl=null,lastPt=null,activePtr=null;" +
            "function cssColor(h){if(!h||h[0]!=='#')return h||'#E53935';if(h.length===9){var a=parseInt(h.slice(1,3),16)/255,r=parseInt(h.slice(3,5),16),g=parseInt(h.slice(5,7),16),b=parseInt(h.slice(7,9),16);return 'rgba('+r+','+g+','+b+','+a.toFixed(3)+')';}return h;}" +
            "function dims(){return {w:Math.max(1,document.body.scrollWidth),h:Math.max(1,document.body.scrollHeight)};}" +
            "function pathD(pts,w,h){if(!pts||!pts.length)return '';var x0=pts[0][0]*w,y0=pts[0][1]*h;if(pts.length===1)return '';var d='M '+x0.toFixed(2)+' '+y0.toFixed(2);var px=x0,py=y0;for(var i=1;i<pts.length;i++){var x=pts[i][0]*w,y=pts[i][1]*h;var mx=(px+x)*0.5,my=(py+y)*0.5;d+=' Q '+px.toFixed(2)+' '+py.toFixed(2)+' '+mx.toFixed(2)+' '+my.toFixed(2);px=x;py=y;}d+=' L '+px.toFixed(2)+' '+py.toFixed(2);return d;}" +
            "function makeEl(s,d){var sw=Math.max(1.5,s.w*d.w);var col=cssColor(s.c);if(s.p.length===1){var c=document.createElementNS(NS,'circle');c.setAttribute('cx',(s.p[0][0]*d.w).toFixed(2));c.setAttribute('cy',(s.p[0][1]*d.h).toFixed(2));c.setAttribute('r',(sw*0.5).toFixed(2));c.setAttribute('fill',col);return c;}var p=document.createElementNS(NS,'path');p.setAttribute('d',pathD(s.p,d.w,d.h));p.setAttribute('fill','none');p.setAttribute('stroke',col);p.setAttribute('stroke-width',sw.toFixed(2));p.setAttribute('stroke-linecap','round');p.setAttribute('stroke-linejoin','round');return p;}" +
            "function renderAll(){var d=dims();svg.setAttribute('viewBox','0 0 '+d.w+' '+d.h);while(svg.firstChild)svg.removeChild(svg.firstChild);for(var i=0;i<strokes.length;i++)svg.appendChild(makeEl(strokes[i],d));if(cur){curEl=makeEl(cur,d);svg.appendChild(curEl);}else{curEl=null;}}" +
            "function norm(cx,cy){var r=document.body.getBoundingClientRect();if(r.width<=0||r.height<=0)return null;var nx=(cx-r.left)/r.width,ny=(cy-r.top)/r.height;return [Math.max(0,Math.min(1,nx)),Math.max(0,Math.min(1,ny))];}" +
            "function cancelDraw(){activePtr=null;cur=null;if(curEl&&curEl.parentNode===svg)svg.removeChild(curEl);curEl=null;lastPt=null;}" +
            "svg.addEventListener('pointerdown',function(e){if(!drawMode||e.button!==0||!e.isPrimary)return;e.preventDefault();activePtr=e.pointerId;try{svg.setPointerCapture(e.pointerId);}catch(ex){}var pt=norm(e.clientX,e.clientY);if(!pt)return;cur={c:penColor,w:penWidth,p:[pt]};lastPt=[e.clientX,e.clientY];var d=dims();curEl=makeEl(cur,d);svg.appendChild(curEl);});" +
            "svg.addEventListener('pointermove',function(e){if(!drawMode||!cur||e.pointerId!==activePtr)return;e.preventDefault();var dx=e.clientX-lastPt[0],dy=e.clientY-lastPt[1];if(dx*dx+dy*dy<4)return;var pt=norm(e.clientX,e.clientY);if(!pt)return;cur.p.push(pt);lastPt=[e.clientX,e.clientY];var d=dims();var nel=makeEl(cur,d);if(curEl&&curEl.parentNode===svg)svg.replaceChild(nel,curEl);else svg.appendChild(nel);curEl=nel;});" +
            "function finishPtr(e){if(!cur||e.pointerId!==activePtr)return;e.preventDefault();try{svg.releasePointerCapture(e.pointerId);}catch(ex){}var fin=cur;activePtr=null;cur=null;curEl=null;lastPt=null;strokes.push(fin);window.chrome.webview.postMessage(JSON.stringify({type:'stroke',c:fin.c,w:fin.w,p:fin.p}));}" +
            "svg.addEventListener('pointerup',finishPtr);" +
            "svg.addEventListener('pointercancel',function(e){if(e.pointerId===activePtr)cancelDraw();});" +
            "window.addEventListener('resize',renderAll);" +
            "if(typeof ResizeObserver!=='undefined'){try{new ResizeObserver(renderAll).observe(document.body);}catch(ex){}}" +
            "window.__dsAnn={" +
            "isDrawing:function(){return drawMode;}," +
            "setMode:function(on,c,w){drawMode=!!on;if(c)penColor=c;if(w)penWidth=w;svg.style.pointerEvents=drawMode?'auto':'none';svg.style.touchAction=drawMode?'none':'auto';svg.style.cursor=drawMode?'crosshair':'default';if(!drawMode)cancelDraw();}," +
            "setStrokes:function(arr){strokes=Array.isArray(arr)?arr:[];renderAll();}," +
            "undo:function(){if(strokes.length){strokes.pop();renderAll();}}," +
            "clear:function(){strokes=[];cancelDraw();renderAll();}" +
            "};renderAll();});";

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
        string docKey;
        Color penColor = Color.FromRgb(0xE5, 0x39, 0x35);
        double penWidth = 0.007;
        bool ready;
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
            docKey = AnnotationStore.KeyOf(item.Path);
            ready = false;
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
                await core.AddScriptToExecuteOnDocumentCreatedAsync(AnnScript);
                core.WebMessageReceived += (s, e) =>
                {
                    try
                    {
                        string text = e.TryGetWebMessageAsString();
                        if (string.IsNullOrEmpty(text)) return;
                        if (text.StartsWith("{", StringComparison.Ordinal))
                        {
                            var wm = JsonSerializer.Deserialize<WebMsg>(text, new JsonSerializerOptions { PropertyNameCaseInsensitive = true });
                            if (wm != null && wm.Type == "stroke" && wm.P != null && wm.P.Count > 0 && !string.IsNullOrEmpty(docKey))
                            {
                                AnnotationStore.Instance.AddStroke(docKey, 0, new AnnotationStroke
                                {
                                    C = string.IsNullOrEmpty(wm.C) ? AnnotationStore.ToHex(penColor) : wm.C,
                                    W = wm.W > 0 ? wm.W : penWidth,
                                    P = wm.P
                                });
                            }
                            return;
                        }
                        RaiseKey(text);
                    }
                    catch { }
                };
                core.NavigationCompleted += (s, e) =>
                {
                    if (released) return;
                    ready = true;
                    web.Visibility = Visibility.Visible;
                    msg.Visibility = Visibility.Collapsed;
                    web.Focus();
                    PushAllToJs();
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
            ready = false;
            docKey = null;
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

        async void ExecJs(string js)
        {
            if (!ready || released || web?.CoreWebView2 == null) return;
            try { await web.CoreWebView2.ExecuteScriptAsync(js); } catch { }
        }

        void PushAllToJs()
        {
            if (!ready || string.IsNullOrEmpty(docKey)) return;
            var strokes = AnnotationStore.Instance.GetStrokes(docKey, 0);
            string json = JsonSerializer.Serialize(strokes, new JsonSerializerOptions { PropertyNamingPolicy = JsonNamingPolicy.CamelCase });
            string hex = AnnotationStore.ToHex(penColor);
            string wStr = penWidth.ToString(CultureInfo.InvariantCulture);
            ExecJs($"if(window.__dsAnn){{window.__dsAnn.setStrokes({json});window.__dsAnn.setMode({(Annotating ? "true" : "false")},'{hex}',{wStr});}}");
        }

        public override void SetAnnotationMode(bool enabled, Color color, double width)
        {
            base.SetAnnotationMode(enabled, color, width);
            penColor = color;
            penWidth = width;
            string hex = AnnotationStore.ToHex(penColor);
            string wStr = penWidth.ToString(CultureInfo.InvariantCulture);
            ExecJs($"if(window.__dsAnn)window.__dsAnn.setMode({(enabled ? "true" : "false")},'{hex}',{wStr});");
        }

        public override bool UndoAnnotation()
        {
            if (string.IsNullOrEmpty(docKey) || !AnnotationStore.Instance.Undo(docKey, 0)) return false;
            ExecJs("if(window.__dsAnn)window.__dsAnn.undo();");
            return true;
        }

        public override bool ClearAnnotations()
        {
            if (string.IsNullOrEmpty(docKey) || !AnnotationStore.Instance.Clear(docKey, 0)) return false;
            ExecJs("if(window.__dsAnn)window.__dsAnn.clear();");
            return true;
        }

        public override bool HasAnnotations() => !string.IsNullOrEmpty(docKey) && AnnotationStore.Instance.HasStrokes(docKey, 0);

        void TryDelete()
        {
            try { if (tempFile != null && File.Exists(tempFile)) File.Delete(tempFile); } catch { }
        }
    }
}
