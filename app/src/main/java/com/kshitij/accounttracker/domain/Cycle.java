package com.kshitij.accounttracker.domain;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;

/** One salary cycle (or any period): an inclusive date range, e.g. 5 Nov – 4 Dec. */
public final class Cycle {
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    public final LocalDate start;
    public final LocalDate end;

    public Cycle(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) throw new IllegalArgumentException("end before start");
        this.start = start;
        this.end = end;
    }

    public boolean contains(LocalDate d) {
        return !d.isBefore(start) && !d.isAfter(end);
    }

    public int lengthDays() {
        return (int) ChronoUnit.DAYS.between(start, end) + 1;
    }

    /** Days remaining including today; 0 once it is over; the full length before it starts. */
    public int daysLeft(LocalDate today) {
        if (today.isAfter(end)) return 0;
        if (today.isBefore(start)) return lengthDays();
        return (int) ChronoUnit.DAYS.between(today, end) + 1;
    }

    /** Days elapsed including today. */
    public int daysElapsed(LocalDate today) {
        if (today.isBefore(start)) return 0;
        if (today.isAfter(end)) return lengthDays();
        return (int) ChronoUnit.DAYS.between(start, today) + 1;
    }

    public String label() {
        return start.format(DAY_MONTH) + " – " + end.format(DAY_MONTH_YEAR);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Cycle)) return false;
        Cycle c = (Cycle) o;
        return start.equals(c.start) && end.equals(c.end);
    }

    @Override
    public int hashCode() {
        return Objects.hash(start, end);
    }

    @Override
    public String toString() {
        return start + ".." + end;
    }
}
