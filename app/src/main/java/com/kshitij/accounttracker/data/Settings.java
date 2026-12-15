package com.kshitij.accounttracker.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.Money;

import java.time.LocalDate;
import java.util.Collection;

/** Non-secret app preferences. Secrets (PIN hash) live in {@code SecurePrefs}. */
public final class Settings {
    public static final String ROLLOVER_SAVINGS = "SAVINGS";
    public static final String ROLLOVER_CARRY = "CARRY";

    private static final String FILE = "settings";
    private static final long UNSET = Long.MIN_VALUE;

    private final SharedPreferences p;

    private Settings(Context c) {
        p = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static Settings of(Context c) {
        return new Settings(c);
    }

    public int cycleStartDay() {
        return p.getInt("cycleStartDay", 1);
    }

    public void setCycleStartDay(int d) {
        p.edit().putInt("cycleStartDay", Math.max(1, Math.min(28, d))).apply();
    }

    public boolean earlySalary() {
        return p.getBoolean("earlySalary", true);
    }

    public void setEarlySalary(boolean v) {
        p.edit().putBoolean("earlySalary", v).apply();
    }

    public String rollover() {
        return p.getString("rollover", ROLLOVER_SAVINGS);
    }

    public void setRollover(String v) {
        p.edit().putString("rollover", v).apply();
    }

    /** End date of the last cycle whose leftover was processed; null if never initialised. */
    public LocalDate lastClosedEnd() {
        long v = p.getLong("lastClosedEnd", UNSET);
        return v == UNSET ? null : LocalDate.ofEpochDay(v);
    }

    public void setLastClosedEnd(LocalDate d) {
        if (d == null) p.edit().remove("lastClosedEnd").apply();
        else p.edit().putLong("lastClosedEnd", d.toEpochDay()).apply();
    }

    public String currency() {
        return p.getString("currency", "₹");
    }

    public void setCurrency(String s) {
        p.edit().putString("currency", s).apply();
        Money.setSymbol(s);
    }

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

    public CycleCalculator calculator(Collection<LocalDate> salaryDates) {
        return new CycleCalculator(cycleStartDay(), earlySalary(), salaryDates);
    }

    /** Wipes cycle/currency settings but keeps security settings. */
    public void resetData() {
        p.edit().remove("lastClosedEnd").apply();
    }
}
