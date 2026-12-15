package com.kshitij.accounttracker.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.kshitij.accounttracker.data.Settings;

/** The alarm went off: show the generic reminder and arm the next one. Reads no financial data. */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Reminders.ACTION_FIRE.equals(intent.getAction())) return;
        Context c = context.getApplicationContext();
        if (!Settings.of(c).reminders()) return;
        Reminders.show(c);
        Reminders.scheduleNext(c);
    }
}
