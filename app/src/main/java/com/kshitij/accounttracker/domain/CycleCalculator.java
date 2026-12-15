package com.kshitij.accounttracker.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.TreeSet;

/**
 * Works out salary cycles.
 *
 * <p>Nominal rule: a cycle starts on {@code startDay} of each month (1–28) and ends the day before
 * the next one. With {@code salaryDriven} on, if a salary income is recorded within
 * {@link #WINDOW_DAYS} days before OR after the nominal start (salary credited early on a Friday,
 * or a few days late), the cycle starts on the day it actually arrived. Spending before a late
 * salary therefore stays in the previous cycle, and everything after it is charged to the new one.
 */
public final class CycleCalculator {
    public static final int WINDOW_DAYS = 6;
    /** Kept for older call sites. */
    public static final int EARLY_WINDOW_DAYS = WINDOW_DAYS;

    private final int startDay;
    private final boolean salaryDriven;
    private final TreeSet<LocalDate> salaryDates = new TreeSet<>();

    public CycleCalculator(int startDay, boolean salaryDriven, Collection<LocalDate> salaryDates) {
        if (startDay < 1 || startDay > 28) throw new IllegalArgumentException("startDay must be 1..28");
        this.startDay = startDay;
        this.salaryDriven = salaryDriven;
        if (salaryDates != null) this.salaryDates.addAll(salaryDates);
    }

    public int startDay() {
        return startDay;
    }

    LocalDate nominalStartFor(LocalDate d) {
        if (d.getDayOfMonth() >= startDay) return d.withDayOfMonth(startDay);
        return d.minusMonths(1).withDayOfMonth(startDay);
    }

    /** The real start of the cycle whose nominal start is {@code nominal}. */
    LocalDate effectiveStart(LocalDate nominal) {
        if (!salaryDriven) return nominal;
        LocalDate first = salaryDates.ceiling(nominal.minusDays(WINDOW_DAYS));
        if (first != null && !first.isAfter(nominal.plusDays(WINDOW_DAYS))) return first;
        return nominal;
    }

    /** True if the start of the cycle with this nominal start was set by an actual salary entry. */
    public boolean startConfirmed(LocalDate nominal) {
        LocalDate first = salaryDates.ceiling(nominal.minusDays(WINDOW_DAYS));
        return salaryDriven && first != null && !first.isAfter(nominal.plusDays(WINDOW_DAYS));
    }

    public Cycle cycleFor(LocalDate d) {
        LocalDate n = nominalStartFor(d);
        LocalDate prev = effectiveStart(n.minusMonths(1));
        LocalDate cur = effectiveStart(n);
        LocalDate next = effectiveStart(n.plusMonths(1));
        if (!d.isBefore(next)) {
            // An early salary has already started the next cycle.
            return new Cycle(next, effectiveStart(n.plusMonths(2)).minusDays(1));
        }
        if (!d.isBefore(cur)) return new Cycle(cur, next.minusDays(1));
        // A late salary: this day still belongs to the previous cycle.
        return new Cycle(prev, cur.minusDays(1));
    }

    public Cycle previous(Cycle c) {
        return cycleFor(c.start.minusDays(1));
    }

    public Cycle next(Cycle c) {
        return cycleFor(c.end.plusDays(1));
    }

    /**
     * Whether a cycle's end can still move: the next cycle's start isn't fixed by a salary entry
     * yet and today is still inside the window in which a late salary could arrive. The rollover
     * waits for such cycles instead of sweeping too early.
     */
    public boolean endIsFinal(Cycle c, LocalDate today) {
        LocalDate nextNominal = nominalStartFor(c.end.plusDays(1));
        if (nextNominal.isBefore(c.end.plusDays(1).minusDays(WINDOW_DAYS))) nextNominal = nextNominal.plusMonths(1);
        if (!salaryDriven || startConfirmed(nextNominal)) return true;
        return today.isAfter(nextNominal.plusDays(WINDOW_DAYS));
    }
}
