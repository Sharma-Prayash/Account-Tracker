package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.RecurringRule;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Due-date arithmetic for scheduled payments. Monthly-style rules keep their anchor day: a rule on
 * the 31st runs on 31 Jan, 28/29 Feb, 31 Mar, so short months don't drift the schedule.
 */
public final class Recurrence {
    private Recurrence() {}

    static int stepMonths(Freq f) {
        switch (f) {
            case QUARTERLY:
                return 3;
            case YEARLY:
                return 12;
            default:
                return 1;
        }
    }

    public static LocalDate clamp(YearMonth ym, int day) {
        return ym.atDay(Math.max(1, Math.min(day, ym.lengthOfMonth())));
    }

    /** First due date on or after {@code start}. */
    public static LocalDate firstDue(LocalDate start, Freq f, int anchorDay) {
        if (f == Freq.WEEKLY) return start;
        YearMonth ym = YearMonth.from(start);
        LocalDate candidate = clamp(ym, anchorDay);
        if (candidate.isBefore(start)) candidate = clamp(ym.plusMonths(stepMonths(f)), anchorDay);
        return candidate;
    }

    public static LocalDate next(LocalDate current, Freq f, int anchorDay) {
        if (f == Freq.WEEKLY) return current.plusWeeks(1);
        return clamp(YearMonth.from(current).plusMonths(stepMonths(f)), anchorDay);
    }

    public static boolean isExhausted(RecurringRule r) {
        if (r.remaining != null && r.remaining <= 0) return true;
        return r.endDate != null && r.nextDue.isAfter(r.endDate);
    }

    /** Due dates from {@code r.nextDue} up to and including {@code today}, at most {@code cap}. */
    public static List<LocalDate> dueUpTo(RecurringRule r, LocalDate today, int cap) {
        List<LocalDate> out = new ArrayList<>();
        if (!r.active) return out;
        LocalDate d = r.nextDue;
        int left = r.remaining == null ? Integer.MAX_VALUE : r.remaining;
        while (!d.isAfter(today) && out.size() < cap && out.size() < left) {
            if (r.endDate != null && d.isAfter(r.endDate)) break;
            out.add(d);
            d = next(d, r.freq, r.anchorDay);
        }
        return out;
    }

    /** Average monthly cost of a rule, for "monthly commitments" totals. */
    public static long monthlyEquivalent(long amount, Freq f) {
        switch (f) {
            case WEEKLY:
                return Math.round(amount * 52.0 / 12.0);
            case QUARTERLY:
                return Math.round(amount / 3.0);
            case YEARLY:
                return Math.round(amount / 12.0);
            default:
                return amount;
        }
    }
}
