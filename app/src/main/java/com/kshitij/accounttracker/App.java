package com.kshitij.accounttracker;

import android.app.Application;
import android.content.Context;

import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.security.AppLock;

public class App extends Application {
    private AppLock lock;

    @Override
    public void onCreate() {
        super.onCreate();
        lock = new AppLock(this);
        registerActivityLifecycleCallbacks(lock);
        Money.setSymbol(Settings.of(this).currency());
    }

    public static AppLock lock(Context c) {
        return ((App) c.getApplicationContext()).lock;
    }
}
