package com.kshitij.accounttracker.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.kshitij.accounttracker.data.entity.FinanceConfig;

import java.time.LocalDate;

/**
 * Device preferences: display, lock, reminders and backup destination. Secrets (PIN hash, backup
 * key) live in {@code SecurePrefs}.
 *
 * <p>Since v0.3 the FINANCIAL settings (cycle day, salary handling, rollover, currency, rollover
 * progress) live in the database ({@link FinanceConfig}), so they can't drift from the entries
 * they govern. The legacy getters below are read only once, to import them (see
 * {@code DataUpgrade}); later writes are mirrored here so an erased-and-recreated database starts
 * from the latest choices.
 */
public final class Settings {
    /** Kept for older call sites; same values as {@link FinanceConfig}. */
    public static final String ROLLOVER_SAVINGS = FinanceConfig.ROLLOVER_SAVINGS;
    public static final String ROLLOVER_CARRY = FinanceConfig.ROLLOVER_CARRY;

    private static final String FILE = "settings";
    private static final long UNSET = Long.MIN_VALUE;

    private final SharedPreferences p;

    private Settings(Context c) {
        p = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static Settings of(Context c) {
        return new Settings(c);
    }

    // ------------------------------------------------------------------ legacy financial (import only)

    int legacyCycleStartDay() {
        return Math.max(1, Math.min(28, p.getInt("cycleStartDay", 1)));
    }

    boolean legacyEarlySalary() {
        return p.getBoolean("earlySalary", true);
    }

    String legacyRollover() {
        return ROLLOVER_CARRY.equals(p.getString("rollover", ROLLOVER_SAVINGS)) ? ROLLOVER_CARRY : ROLLOVER_SAVINGS;
    }

    LocalDate legacyLastClosedEnd() {
        long v = p.getLong("lastClosedEnd", UNSET);
        return v == UNSET ? null : LocalDate.ofEpochDay(v);
    }

    /** Last currency symbol used: shown before the database is open. */
    public String currency() {
        return p.getString("currency", "₹");
    }

    /** Mirrors the financial settings (not the rollover progress) after they change. */
    void mirror(FinanceConfig c) {
        p.edit().putInt("cycleStartDay", c.cycleStartDay)
                .putBoolean("earlySalary", c.salaryDriven)
                .putString("rollover", c.rollover)
                .putString("currency", c.currency)
                .remove("lastClosedEnd")
                .apply();
    }

    // ------------------------------------------------------------------ lock & display

    /** Seconds in background before the app locks again; 0 = immediately. */
    public int autoLockSeconds() {
        return p.getInt("autoLockSec", 30);
    }

    public void setAutoLockSeconds(int s) {
        p.edit().putInt("autoLockSec", s).apply();
    }

    public boolean biometric() {
        return p.getBoolean("biometric", false);
    }

    public void setBiometric(boolean v) {
        p.edit().putBoolean("biometric", v).apply();
    }

    public boolean setupDone() {
        return p.getBoolean("setupDone", false);
    }

    public void setSetupDone(boolean v) {
        p.edit().putBoolean("setupDone", v).apply();
    }

    /** Privacy mode: amounts and charts are hidden on screen. */
    public boolean maskAmounts() {
        return p.getBoolean("maskAmounts", false);
    }

    public void setMaskAmounts(boolean v) {
        p.edit().putBoolean("maskAmounts", v).apply();
    }

    // ------------------------------------------------------------------ reminders

    /** Generic due-date reminders (no names or amounts in the notification). */
    public boolean reminders() {
        return p.getBoolean("reminders", false);
    }

    public void setReminders(boolean v) {
        p.edit().putBoolean("reminders", v).apply();
    }

    /** Upcoming due DAYS only (epoch days, comma-separated): no names, no amounts. */
    public String reminderDays() {
        return p.getString("reminderDays", "");
    }

    public void setReminderDays(String v) {
        p.edit().putString("reminderDays", v == null ? "" : v).apply();
    }

    // ------------------------------------------------------------------ automatic backups

    public boolean autoBackup() {
        return p.getBoolean("autoBackup", false);
    }

    public void setAutoBackup(boolean v) {
        p.edit().putBoolean("autoBackup", v).apply();
    }

    /** Folder (tree URI) chosen by the user for backup copies, or null. */
    public String backupFolder() {
        return p.getString("backupFolder", null);
    }

    public void setBackupFolder(String uri) {
        String old = backupFolder();
        SharedPreferences.Editor e = p.edit();
        if (uri == null) e.remove("backupFolder");
        else e.putString("backupFolder", uri);
        // A different folder: this installation owns nothing in it yet.
        if (old == null || !old.equals(uri)) e.remove("backupOwned");
        e.commit();
    }

    /**
     * The backup files THIS installation wrote and verified in the current folder, oldest first:
     * one "sequence|documentId" per line. Only these are ever pruned; any other file in the folder
     * (another phone's, an older install's, a renamed copy) is never touched. A sequence number,
     * not the clock, orders them, so a clock change can't make the newest copy look oldest.
     */
    public java.util.List<String[]> backupOwned() {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        for (String line : p.getString("backupOwned", "").split("\n")) {
            int bar = line.indexOf('|');
            if (bar <= 0) continue;
            out.add(new String[]{line.substring(0, bar), line.substring(bar + 1)});
        }
        out.sort((a, b) -> Long.compare(parse(a[0]), parse(b[0])));
        return out;
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public void setBackupOwned(java.util.List<String[]> entries) {
        StringBuilder sb = new StringBuilder();
        for (String[] e : entries) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e[0]).append('|').append(e[1]);
        }
        p.edit().putString("backupOwned", sb.toString()).commit();
    }

    /** Next sequence number for an owned backup. */
    public long nextBackupSeq() {
        long n = p.getLong("backupSeq", 0) + 1;
        p.edit().putLong("backupSeq", n).commit();
        return n;
    }

    /** How many verified copies to keep in the folder. */
    public int backupKeep() {
        return Math.max(1, Math.min(30, p.getInt("backupKeep", 5)));
    }

    public void setBackupKeep(int n) {
        p.edit().putInt("backupKeep", n).apply();
    }

    /** Days between automatic backups. */
    public int backupEveryDays() {
        return Math.max(1, Math.min(30, p.getInt("backupEveryDays", 7)));
    }

    public void setBackupEveryDays(int n) {
        p.edit().putInt("backupEveryDays", n).apply();
    }

    /** When the last backup was written AND verified (epoch ms), 0 = never. */
    public long lastBackupOkAt() {
        return p.getLong("lastBackupOkAt", 0);
    }

    public String lastBackupName() {
        return p.getString("lastBackupName", null);
    }

    /** Why the last automatic backup failed, or null. */
    public String lastBackupError() {
        return p.getString("lastBackupError", null);
    }

    public void recordBackupOk(long at, String name) {
        p.edit().putLong("lastBackupOkAt", at).putString("lastBackupName", name).remove("lastBackupError").commit();
    }

    public void recordBackupError(String reason) {
        p.edit().putString("lastBackupError", reason == null ? "Unknown error" : reason).commit();
    }

    // ------------------------------------------------------------------ reset

    /** After "erase all data": forget rollover progress and backup status (security settings stay). */
    public void resetData() {
        p.edit().remove("lastClosedEnd").remove("reminderDays").remove("lastBackupError").apply();
    }
}
