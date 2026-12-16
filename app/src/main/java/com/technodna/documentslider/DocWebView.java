package com.technodna.documentslider;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.List;

/** WebView that shows a converted Word document; supports freehand SVG annotations, single tap chrome toggle, pinch zoom. */
@SuppressLint("SetJavaScriptEnabled")
public class DocWebView extends WebView implements AnnotatableView {
    private static final String ANN_SCRIPT =
            "<script>(function(){if(window.__dsAnn)return;"
            + "var NS='http://www.w3.org/2000/svg';"
            + "document.body.style.position='relative';"
            + "var svg=document.createElementNS(NS,'svg');"
            + "svg.id='__ds_ann';"
            + "svg.setAttribute('style','position:absolute;top:0;left:0;width:100%;height:100%;pointer-events:none;z-index:99999;overflow:visible');"
            + "document.body.appendChild(svg);"
            + "var strokes=[],drawMode=false,penColor='#FFE53935',penWidth=0.007,cur=null,curEl=null,lastPt=null;"
            + "function cssColor(h){if(!h||h[0]!=='#')return h||'#E53935';if(h.length===9){var a=parseInt(h.slice(1,3),16)/255,r=parseInt(h.slice(3,5),16),g=parseInt(h.slice(5,7),16),b=parseInt(h.slice(7,9),16);return 'rgba('+r+','+g+','+b+','+a.toFixed(3)+')';}return h;}"
            + "function dims(){return {w:Math.max(1,document.body.scrollWidth),h:Math.max(1,document.body.scrollHeight)};}"
            + "function pathD(pts,w,h){if(!pts||!pts.length)return '';var x0=pts[0][0]*w,y0=pts[0][1]*h;if(pts.length===1)return '';var d='M '+x0.toFixed(2)+' '+y0.toFixed(2);var px=x0,py=y0;for(var i=1;i<pts.length;i++){var x=pts[i][0]*w,y=pts[i][1]*h;var mx=(px+x)*0.5,my=(py+y)*0.5;d+=' Q '+px.toFixed(2)+' '+py.toFixed(2)+' '+mx.toFixed(2)+' '+my.toFixed(2);px=x;py=y;}d+=' L '+px.toFixed(2)+' '+py.toFixed(2);return d;}"
            + "function makeEl(s,d){var sw=Math.max(1.5,s.w*d.w);var col=cssColor(s.c);if(s.p.length===1){var c=document.createElementNS(NS,'circle');c.setAttribute('cx',(s.p[0][0]*d.w).toFixed(2));c.setAttribute('cy',(s.p[0][1]*d.h).toFixed(2));c.setAttribute('r',(sw*0.5).toFixed(2));c.setAttribute('fill',col);return c;}var p=document.createElementNS(NS,'path');p.setAttribute('d',pathD(s.p,d.w,d.h));p.setAttribute('fill','none');p.setAttribute('stroke',col);p.setAttribute('stroke-width',sw.toFixed(2));p.setAttribute('stroke-linecap','round');p.setAttribute('stroke-linejoin','round');return p;}"
            + "function renderAll(){var d=dims();svg.setAttribute('viewBox','0 0 '+d.w+' '+d.h);while(svg.firstChild)svg.removeChild(svg.firstChild);for(var i=0;i<strokes.length;i++)svg.appendChild(makeEl(strokes[i],d));if(cur){curEl=makeEl(cur,d);svg.appendChild(curEl);}else{curEl=null;}}"
            + "function norm(cx,cy){var r=document.body.getBoundingClientRect();if(r.width<=0||r.height<=0)return null;var nx=(cx-r.left)/r.width,ny=(cy-r.top)/r.height;return [Math.max(0,Math.min(1,nx)),Math.max(0,Math.min(1,ny))];}"
            + "function startDraw(cx,cy){var pt=norm(cx,cy);if(!pt)return;cur={c:penColor,w:penWidth,p:[pt]};lastPt=[cx,cy];var d=dims();curEl=makeEl(cur,d);svg.appendChild(curEl);}"
            + "function moveDraw(cx,cy){if(!cur)return;var dx=cx-lastPt[0],dy=cy-lastPt[1];if(dx*dx+dy*dy<4)return;var pt=norm(cx,cy);if(!pt)return;cur.p.push(pt);lastPt=[cx,cy];var d=dims();var nel=makeEl(cur,d);if(curEl&&curEl.parentNode===svg)svg.replaceChild(nel,curEl);else svg.appendChild(nel);curEl=nel;}"
            + "function endDraw(){if(!cur)return;var fin=cur;cur=null;curEl=null;lastPt=null;strokes.push(fin);if(window.AndroidAnn&&window.AndroidAnn.onStroke)window.AndroidAnn.onStroke(JSON.stringify(fin));}"
            + "function cancelDraw(){cur=null;if(curEl&&curEl.parentNode===svg)svg.removeChild(curEl);curEl=null;lastPt=null;}"
            + "var __dsOpts=false;try{var __o=Object.defineProperty({},'passive',{get:function(){__dsOpts={passive:false};}});window.addEventListener('__dst',null,__o);}catch(ex){}"
            + "svg.addEventListener('touchstart',function(e){if(!drawMode)return;if(e.touches.length>1){if(cur&&cur.p.length>2)endDraw();else cancelDraw();return;}e.preventDefault();var t=e.touches[0];startDraw(t.clientX,t.clientY);},__dsOpts);"
            + "svg.addEventListener('touchmove',function(e){if(!drawMode||!cur)return;if(e.touches.length>1){cancelDraw();return;}e.preventDefault();var t=e.touches[0];moveDraw(t.clientX,t.clientY);},__dsOpts);"
            + "svg.addEventListener('touchend',function(e){if(!drawMode||!cur)return;e.preventDefault();endDraw();},__dsOpts);"
            + "svg.addEventListener('touchcancel',function(){cancelDraw();});"
            + "window.addEventListener('resize',renderAll);window.addEventListener('load',renderAll);"
            + "if(typeof ResizeObserver!=='undefined'){try{new ResizeObserver(renderAll).observe(document.body);}catch(ex){}}"
            + "window.__dsAnn={"
            + "setMode:function(on,c,w){drawMode=!!on;if(c)penColor=c;if(w)penWidth=w;svg.style.pointerEvents=drawMode?'auto':'none';svg.style.touchAction=drawMode?'none':'auto';if(!drawMode)cancelDraw();},"
            + "setStrokes:function(arr){strokes=Array.isArray(arr)?arr:[];renderAll();},"
            + "undo:function(){if(strokes.length){strokes.pop();renderAll();}},"
            + "clear:function(){strokes=[];cancelDraw();renderAll();}"
            + "};renderAll();})();</script>";

    private Runnable tapListener;
    private int token;
    private final GestureDetector taps;
    private String docKey;
    private boolean annotating;
    private int penColor = 0xFFE53935;
    private float penWidth = 0.007f;
    private boolean contentLoaded;
    private boolean pageReady;

    public DocWebView(Context c) {
        super(c);
        setBackgroundColor(0xFFFFFFFF);
        WebSettings s = getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        addJavascriptInterface(new AnnBridge(), "AndroidAnn");
        setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (!contentLoaded) return;
                pageReady = true;
                pushAllToJs();
            }
        });
        taps = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (tapListener != null) tapListener.run();
                return false;
            }
        });
    }

    private final class AnnBridge {
        @JavascriptInterface
        public void onStroke(final String json) {
            final String key = docKey;
            Bg.UI.post(new Runnable() {
                @Override
                public void run() {
                    if (key == null || !key.equals(docKey)) return;
                    AnnotationStore.Stroke s = AnnotationStore.strokeFromJson(json);
                    if (s != null) AnnotationStore.get(getContext()).addStroke(key, 0, s);
                }
            });
        }
    }

    public void setTapListener(Runnable r) {
        tapListener = r;
    }

    public void open(final MediaItem item) {
        final int my = ++token;
        docKey = item != null ? item.uri : null;
        contentLoaded = false;
        pageReady = false;
        loadDataWithBaseURL(null, "<html><body style='font-family:sans-serif;color:#777;text-align:center;padding-top:40vh'>"
                        + Lang.t(getContext(), "Loading document…", "Memuat dokumen…") + "</body></html>",
                "text/html", "utf-8", null);
        final Context ctx = getContext().getApplicationContext();
        Bg.call(new java.util.concurrent.Callable<String>() {
            @Override
            public String call() {
                return injectScript(WordConverter.toHtml(ctx, item));
            }
        }, new Bg.Callback<String>() {
            @Override
            public void done(String html) {
                if (my != token || html == null) return;
                contentLoaded = true;
                pageReady = false;
                loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
            }
        });
    }

    private static String injectScript(String html) {
        if (html == null) return null;
        int idx = html.lastIndexOf("</body>");
        if (idx >= 0) return html.substring(0, idx) + ANN_SCRIPT + html.substring(idx);
        return html + ANN_SCRIPT;
    }

    public void release() {
        token++;
        docKey = null;
        contentLoaded = false;
        pageReady = false;
        loadUrl("about:blank");
    }

    private void evalJs(String js) {
        if (!pageReady) return;
        if (Build.VERSION.SDK_INT >= 19) evaluateJavascript(js, null);
        else loadUrl("javascript:(function(){" + js + "})();void(0);");
    }

    private void pushAllToJs() {
        if (!pageReady || docKey == null) return;
        List<AnnotationStore.Stroke> list = AnnotationStore.get(getContext()).getStrokes(docKey, 0);
        String arrJson = AnnotationStore.toJsonArray(list).toString();
        evalJs("if(window.__dsAnn){window.__dsAnn.setStrokes(" + arrJson + ");window.__dsAnn.setMode("
                + (annotating ? "true" : "false") + ",'" + AnnotationStore.colorToHex(penColor) + "'," + penWidth + ");}");
    }

    @Override
    public void setAnnotationMode(boolean enabled, int color, float width) {
        annotating = enabled;
        penColor = color;
        penWidth = width;
        if (pageReady) {
            evalJs("if(window.__dsAnn)window.__dsAnn.setMode("
                    + (annotating ? "true" : "false") + ",'" + AnnotationStore.colorToHex(penColor) + "'," + penWidth + ");");
        }
    }

    @Override
    public boolean undoAnnotation() {
        if (docKey == null || !AnnotationStore.get(getContext()).undo(docKey, 0)) return false;
        evalJs("if(window.__dsAnn)window.__dsAnn.undo();");
        return true;
    }

    @Override
    public boolean clearAnnotations() {
        if (docKey == null || !AnnotationStore.get(getContext()).clear(docKey, 0)) return false;
        evalJs("if(window.__dsAnn)window.__dsAnn.clear();");
        return true;
    }

    @Override
    public boolean hasAnnotations() {
        return docKey != null && AnnotationStore.get(getContext()).hasStrokes(docKey, 0);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (annotating) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return super.onTouchEvent(e);
        }
        taps.onTouchEvent(e);
        return super.onTouchEvent(e);
    }
}
