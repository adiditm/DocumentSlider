package com.technodna.documentslider;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tiny background-work helper. */
public final class Bg {
    public interface Callback<T> {
        void done(T result);
    }

    public static final ExecutorService IO = Executors.newFixedThreadPool(3);
    public static final Handler UI = new Handler(Looper.getMainLooper());

    private Bg() {
    }

    public static <T> void call(final Callable<T> work, final Callback<T> cb) {
        IO.execute(new Runnable() {
            @Override
            public void run() {
                T r = null;
                try {
                    r = work.call();
                } catch (Throwable ignored) {
                }
                final T res = r;
                UI.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(res);
                    }
                });
            }
        });
    }
}
