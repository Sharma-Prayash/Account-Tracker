package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import java.time.LocalDate;

/**
 * v3: the financial settings and rollover progress, in ONE database row (id = 1). They live in
 * the same encrypted database as the entries they govern, so a restore, a rollover or an
 * interrupted write always leaves settings and entries consistent: both change in one
 * transaction or neither does. Display and lock preferences stay in {@code Settings}.
 */
@Entity(tableName = "finance_config")
public class FinanceConfig {
    public static final long ID = 1;
    public static final String ROLLOVER_SAVINGS = "SAVINGS";
    public static final String ROLLOVER_CARRY = "CARRY";

    @PrimaryKey
    public long id = ID;

    /** Day of month (1–28) a salary cycle nominally starts. */
    public int cycleStartDay = 1;

    /** The cycle starts on the day salary is credited, if it's within 6 days of the nominal day. */
    public boolean salaryDriven = true;

    /** {@link #ROLLOVER_SAVINGS} or {@link #ROLLOVER_CARRY}. */
    @NonNull
    public String rollover = ROLLOVER_SAVINGS;

    @NonNull
    public String currency = "₹";

    /** End of the last finished cycle whose leftover was processed; null = not started yet. */
    public LocalDate lastClosedEnd;

    /**
     * The rollover started tracking after this day. Cycles that ended on or before it were never
     * swept (carry-forward mode, or before the app was set up) and are never recalculated.
     */
    public LocalDate rolloverFrom;

    /**
     * The earliest day whose end-of-cycle moves still need recalculating because a correction was
     * blocked (it would have changed a CLOSED account). Saved in the same transaction as the entries
     * that caused it, kept until a recalculation covering that day succeeds; null = nothing pending.
     */
    public LocalDate pendingRepairFrom;

    /** Which one-time data upgrades have run (see {@code DataUpgrade}). */
    public int dataVersion;

    /** Incremented on every write. */
    public long revision;
    public long updatedAt;

    public boolean sweeps() {
        return ROLLOVER_SAVINGS.equals(rollover);
    }

    public FinanceConfig copy() {
        FinanceConfig c = new FinanceConfig();
        c.id = id;
        c.cycleStartDay = cycleStartDay;
        c.salaryDriven = salaryDriven;
        c.rollover = rollover;
        c.currency = currency;
        c.lastClosedEnd = lastClosedEnd;
        c.rolloverFrom = rolloverFrom;
        c.pendingRepairFrom = pendingRepairFrom;
        c.dataVersion = dataVersion;
        c.revision = revision;
        c.updatedAt = updatedAt;
        return c;
    }
}
