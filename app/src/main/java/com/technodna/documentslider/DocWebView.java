package com.technodna.documentslider;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.webkit.WebSettings;
import android.webkit.WebView;

/** WebView that shows a converted Word document; single tap toggles the viewer chrome, pinch zooms. */
@SuppressLint("SetJavaScriptEnabled")
public class DocWebView extends WebView {
    private Runnable tapListener;
    private int token;
    private final GestureDetector taps;

    public DocWebView(Context c) {
        super(c);
        setBackgroundColor(0xFFFFFFFF);
        WebSettings s = getSettings();
        s.setJavaScriptEnabled(false);
        s.setAllowFileAccess(false);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        taps = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (tapListener != null) tapListener.run();
                return false;
            }
        });
    }

    public void setTapListener(Runnable r) {
        tapListener = r;
    }

    public void open(final MediaItem item) {
        final int my = ++token;
        loadDataWithBaseURL(null, "<html><body style='font-family:sans-serif;color:#777;text-align:center;padding-top:40vh'>Memuat dokumen…</body></html>",
                "text/html", "utf-8", null);
        final Context ctx = getContext().getApplicationContext();
        Bg.call(new java.util.concurrent.Callable<String>() {
            @Override
            public String call() {
                return WordConverter.toHtml(ctx, item);
            }
        }, new Bg.Callback<String>() {
            @Override
            public void done(String html) {
                if (my != token || html == null) return;
                loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
            }
        });
    }

    public void release() {
        token++;
        loadUrl("about:blank");
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        taps.onTouchEvent(e);
        return super.onTouchEvent(e);
    }
}
