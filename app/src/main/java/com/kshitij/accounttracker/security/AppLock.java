package com.kshitij.accounttracker.security;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.SystemClock;

import com.kshitij.accounttracker.data.Settings;

/**
 * Tracks whether the app is unlocked. Locks again when the app has been in the background longer
 * than the auto-lock timeout. Uses the monotonic clock, so changing the phone's time can't
 * extend an unlocked session.
 */
public final class AppLock implements Application.ActivityLifecycleCallbacks {
    private final Application app;
    private boolean unlocked;
    private int started;
    private long backgroundAt = -1;
    private boolean ignoreNextBackground;

    public AppLock(Application app) {
        this.app = app;
    }

    public boolean isUnlocked() {
        return unlocked;
    }

    public void unlock() {
        unlocked = true;
        backgroundAt = -1;
    }

    public void lock() {
        unlocked = false;
    }

    /** Call before opening the system file picker so returning from it doesn't relock. */
    public void expectExternalActivity() {
        ignoreNextBackground = true;
    }

    @Override
    public void onActivityStarted(Activity a) {
        started++;
        if (started == 1 && backgroundAt >= 0) {
            long away = SystemClock.elapsedRealtime() - backgroundAt;
            long limit = Settings.of(app).autoLockSeconds() * 1000L;
            if (ignoreNextBackground && away < 10 * 60_000L) {
                // Back from the file picker within 10 minutes: stay unlocked.
            } else if (away >= limit) {
                unlocked = false;
            }
            ignoreNextBackground = false;
            backgroundAt = -1;
        }
    }

    @Override
    public void onActivityStopped(Activity a) {
        started = Math.max(0, started - 1);
        if (started == 0 && !a.isChangingConfigurations()) backgroundAt = SystemClock.elapsedRealtime();
    }

    @Override
    public void onActivityCreated(Activity a, Bundle b) {}

    @Override
    public void onActivityResumed(Activity a) {}

    @Override
    public void onActivityPaused(Activity a) {}

    @Override
    public void onActivitySaveInstanceState(Activity a, Bundle b) {}

    @Override
    public void onActivityDestroyed(Activity a) {}
}
