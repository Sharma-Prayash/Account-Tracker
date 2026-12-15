package com.kshitij.accounttracker.data;

import android.os.SystemClock;
import android.util.Log;

import com.kshitij.accounttracker.BuildConfig;

/**
 * Timing probes for profiling on a real device (debug builds only): unlock maintenance, snapshot
 * load, transaction-list queries. Logs durations and row counts, never amounts or names.
 * Read with: {@code adb logcat -s AT-Perf}.
 */
public final class Perf {
    private static final String TAG = "AT-Perf";

    private Perf() {}

    public static long start() {
        return SystemClock.elapsedRealtimeNanos();
    }

    public static void log(String what, long startNanos, String counts) {
        if (!BuildConfig.DEBUG) return;
        long ms = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000;
        Log.d(TAG, what + ": " + ms + " ms" + (counts == null ? "" : " (" + counts + ")"));
    }
}
