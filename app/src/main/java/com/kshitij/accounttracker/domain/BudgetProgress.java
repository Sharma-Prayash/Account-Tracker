package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.util.Set;

/** Spending against one budget over one period. */
public final class BudgetProgress {
    public final Cycle period;
    public final long limit;
    public long spent;
    private final LocalDate today;

    private BudgetProgress(Cycle period, long limit, LocalDate today) {
        this.period = period;
        this.limit = limit;
        this.today = today;
    }

    /**
     * @param categoryIds categories counted, with subcategories already expanded; empty = all expenses
     */
    public static BudgetProgress compute(Iterable<Txn> txns, Set<Long> categoryIds, Cycle period,
                                         long limit, LocalDate today) {
        BudgetProgress p = new BudgetProgress(period, limit, today);
        for (Txn t : txns) {
            if (t.type != TxType.EXPENSE || !period.contains(t.date)) continue;
            if (!categoryIds.isEmpty() && (t.categoryId == null || !categoryIds.contains(t.categoryId))) continue;
            p.spent += t.amount;
        }
        return p;
    }

    public long left() {
        return limit - spent;
    }

    public int daysLeft() {
        return period.daysLeft(today);
    }

    public long perDay() {
        int d = daysLeft();
        long left = left();
        return (d <= 0 || left <= 0) ? 0 : left / d;
    }

    /** Projected spend by the end of the period at the current pace. */
    public long forecast() {
        int elapsed = period.daysElapsed(today);
        if (elapsed <= 0) return 0;
        if (elapsed >= period.lengthDays()) return spent;
        return Math.round((double) spent * period.lengthDays() / elapsed);
    }

    /** 0..1+ share of the limit used. */
    public float fraction() {
        if (limit <= 0) return spent > 0 ? 1f : 0f;
        return (float) spent / (float) limit;
    }
}
