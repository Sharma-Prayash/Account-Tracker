package com.kshitij.accounttracker.ui;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One background thread for all database work: reads never block the UI, and writes are
 * naturally serialised (no two writes race).
 */
public final class Bg {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "db-io");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Work<T> {
        T run() throws Exception;
    }

    public interface Done<T> {
        void done(T result);
    }

    private Bg() {}

    public static <T> void run(Activity a, Work<T> work, Done<T> done) {
        run(a, work, done, null);
    }

    public static <T> void run(Activity a, Work<T> work, Done<T> done, Done<Exception> fail) {
        IO.execute(() -> {
            try {
                T result = work.run();
                MAIN.post(() -> {
                    if (alive(a) && done != null) done.done(result);
                });
            } catch (Exception e) {
                MAIN.post(() -> {
                    if (!alive(a)) return;
                    if (fail != null) fail.done(e);
                    else Ui.toast(a, "Something went wrong: " + e.getMessage());
                });
            }
        });
    }

    static boolean alive(Activity a) {
        return a != null && !a.isFinishing() && !a.isDestroyed();
    }
}
