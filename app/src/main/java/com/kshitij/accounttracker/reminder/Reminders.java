package com.kshitij.accounttracker.reminder;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.app.NotificationManagerCompat;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.ui.LockActivity;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Optional, generic due-date reminders. The notification never contains a name or an amount:
 * "Something may be due today. Open the app to check." Only the upcoming due DAYS are kept
 * outside the encrypted database (as plain day numbers), so a reminder can fire while the app is
 * locked. Posting entries still happens only inside the unlocked app.
 */
public final class Reminders {
    static final String CHANNEL = "due_reminders";
    static final String ACTION_FIRE = "com.kshitij.accounttracker.REMINDER";
    private static final int HOUR = 9;
    private static final int NOTIFICATION_ID = 1001;

    private Reminders() {}

    /** Called after each unlock with the upcoming due days. */
    public static void update(Context context, List<LocalDate> days) {
        Context c = context.getApplicationContext();
        Settings st = Settings.of(c);
        if (!st.reminders()) {
            st.setReminderDays("");
            cancel(c);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (LocalDate d : days) {
            if (sb.length() > 0) sb.append(',');
            sb.append(d.toEpochDay());
        }
        st.setReminderDays(sb.toString());
        scheduleNext(c);
    }

    /** Arms the alarm for the next stored day after today (9:00 local time), if any. */
    static void scheduleNext(Context c) {
        Settings st = Settings.of(c);
        LocalDate today = AppClock.today();
        LocalDate next = null;
        for (String s : st.reminderDays().split(",")) {
            if (s.isEmpty()) continue;
            try {
                LocalDate d = LocalDate.ofEpochDay(Long.parseLong(s));
                if (d.isAfter(today) && (next == null || d.isBefore(next))) next = d;
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        if (next == null || !st.reminders()) {
            cancel(c);
            return;
        }
        long at = next.atTime(LocalTime.of(HOUR, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        // Inexact on purpose: a reminder a little late is fine, and it needs no exact-alarm permission.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(c));
    }

    public static void cancel(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pending(c));
    }

    private static PendingIntent pending(Context c) {
        Intent i = new Intent(c, ReminderReceiver.class).setAction(ACTION_FIRE);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void ensureChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Due-date reminders", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("A generic nudge on days a scheduled payment may be due. No names or amounts.");
        ch.setLockscreenVisibility(android.app.Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }

    /** True if the system lets this app show notifications. */
    public static boolean allowed(Context c) {
        return NotificationManagerCompat.from(c).areNotificationsEnabled();
    }

    /** Shows the generic reminder (no names, no amounts). */
    static void show(Context c) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return; // denied: the in-app catch-up on unlock still covers everything
        }
        if (!allowed(c)) return;
        ensureChannel(c);
        Intent open = new Intent(c, LockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_lock)
                .setContentTitle("Account Tracker")
                .setContentText("Something may be due today. Open the app to confirm or skip it.")
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(pi)
                .setAutoCancel(true);
        try {
            NotificationManagerCompat.from(c).notify(NOTIFICATION_ID, b.build());
        } catch (SecurityException ignored) {
            // permission revoked between the check and the post
        }
    }
}
