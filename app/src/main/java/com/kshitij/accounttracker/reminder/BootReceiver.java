package com.kshitij.accounttracker.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.kshitij.accounttracker.data.Settings;

/** Alarms are cleared by a reboot: re-arm the next reminder. Only handles BOOT_COMPLETED. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Context c = context.getApplicationContext();
        if (Settings.of(c).reminders()) Reminders.scheduleNext(c);
    }
}
