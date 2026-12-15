package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.util.Set;

/**
 * What happened to the Monthly fund (your salary money) during one cycle.
 *
 * <pre>
 * available = carriedOver + income + movedIn + otherIn + loanReturns + adjustments
 * left      = available − spent − invested − saved − lent
 * </pre>
 * {@code left} always equals the total Monthly balance at the end of the cycle.
 * Spending paid from Savings or the Invest reserve is reported separately and never reduces
 * {@code left}. Money held for others never touches Monthly.
 */
public final class CycleStats {
    public final Cycle cycle;

    /** Monthly money left over from earlier cycles (balance the day before the cycle starts). */
    public long carriedOver;
    /** Income credited to the Monthly fund. */
    public long income;
    /** Part of {@link #income} in salary categories. */
    public long salary;
    /** Income credited straight to Savings / Invest reserve. */
    public long incomeElsewhere;
    /** Moved into Monthly from Savings or the Invest reserve. */
    public long movedIn;
    /** Withdrawals from investments credited to Monthly. */
    public long otherIn;
    /** Loan repayments (with interest) credited to Monthly. */
    public long loanReturns;
    /** Balance corrections on Monthly, and Monthly money marked as / released from others' money. */
    public long adjustments;

    public long spent;
    /** Invested from Monthly: direct investments plus money earmarked to the Invest reserve. */
    public long invested;
    /** Moved from Monthly to Savings, including the automatic end-of-cycle rollover. */
    public long saved;
    /** Lent to people from Monthly. */
    public long lent;

    public long spentFromSavings;
    public long spentFromReserve;
    /** Investments paid from Savings or the Invest reserve. */
    public long investedFromOtherFunds;
    /** Lent from Savings or the Invest reserve. */
    public long lentFromOtherFunds;

    /**
     * Net effect on Monthly of entries inside this cycle dated after the as-of day (planned
     * entries). They are NOT part of {@link #left()}: that is today's real Monthly balance.
     */
    public long plannedMonthly;
    /** Number of planned entries inside this cycle. */
    public int plannedCount;

    private CycleStats(Cycle cycle) {
        this.cycle = cycle;
    }

    public long available() {
        return carriedOver + income + movedIn + otherIn + loanReturns + adjustments;
    }

    public long left() {
        return available() - spent - invested - saved - lent;
    }

    /** Money to spend per remaining day; 0 when nothing is left or the cycle is over. */
    public long perDayLeft(LocalDate today) {
        int days = cycle.daysLeft(today);
        long left = left();
        if (days <= 0 || left <= 0) return 0;
        return left / days;
    }

    public static CycleStats compute(Iterable<Txn> txns, Cycle cycle, Set<Long> salaryCategoryIds) {
        return compute(txns, cycle, salaryCategoryIds, null);
    }

    /**
     * @param asOf only entries dated on or before this day count (completed entries); later ones
     *             are reported as planned. {@code null} counts everything.
     *             {@code left()} then equals the total Monthly balance at min(asOf, cycle end).
     */
    public static CycleStats compute(Iterable<Txn> txns, Cycle cycle, Set<Long> salaryCategoryIds, LocalDate asOf) {
        CycleStats s = new CycleStats(cycle);
        for (Txn t : txns) {
            if (asOf != null && t.date.isAfter(asOf)) {
                if (cycle.contains(t.date)) {
                    s.plannedMonthly += monthlyEffect(t);
                    s.plannedCount++;
                }
                continue;
            }
            if (t.date.isBefore(cycle.start)) {
                s.carriedOver += monthlyEffect(t);
                continue;
            }
            if (t.date.isAfter(cycle.end)) continue;
            boolean monthly = t.fund == Fund.MONTHLY;
            switch (t.type) {
                case INCOME:
                    if (monthly) {
                        s.income += t.amount;
                        if (t.categoryId != null && salaryCategoryIds.contains(t.categoryId)) s.salary += t.amount;
                    } else {
                        s.incomeElsewhere += t.amount;
                    }
                    break;
                case EXPENSE:
                    if (monthly) s.spent += t.amount;
                    else if (t.fund == Fund.SAVINGS) s.spentFromSavings += t.amount;
                    else s.spentFromReserve += t.amount;
                    break;
                case INVEST:
                    if (monthly) s.invested += t.amount;
                    else s.investedFromOtherFunds += t.amount;
                    break;
                case LEND:
                    if (monthly) s.lent += t.amount;
                    else s.lentFromOtherFunds += t.amount;
                    break;
                case LEND_RETURN:
                    if (monthly) s.loanReturns += t.amount;
                    break;
                case REDEEM:
                    if (monthly) s.otherIn += t.amount;
                    break;
                case ADJUST:
                case HOLD_MARK:
                case HOLD_RELEASE:
                    s.adjustments += monthlyEffect(t);
                    break;
                case TRANSFER: {
                    Fund to = t.toFund != null ? t.toFund : Fund.MONTHLY;
                    if (t.toAccountId == null) break;
                    if (monthly && to == Fund.SAVINGS) s.saved += t.amount;
                    else if (monthly && to == Fund.INVEST) s.invested += t.amount;
                    else if (monthly && to == Fund.HELD) s.adjustments -= t.amount;
                    else if (!monthly && to == Fund.MONTHLY) s.movedIn += t.amount;
                    // Monthly→Monthly between accounts and moves among other funds don't change salary money.
                    break;
                }
                default:
                    break;
            }
        }
        return s;
    }

    /** Signed effect of an entry on the combined Monthly fund across all accounts. */
    static long monthlyEffect(Txn t) {
        switch (t.type) {
            case INCOME:
            case REDEEM:
            case ADJUST:
            case LEND_RETURN:
            case HOLD_RELEASE:
                return t.fund == Fund.MONTHLY ? t.amount : 0;
            case EXPENSE:
            case INVEST:
            case LEND:
            case HOLD_MARK:
                return t.fund == Fund.MONTHLY ? -t.amount : 0;
            case TRANSFER: {
                if (t.toAccountId == null) return t.fund == Fund.MONTHLY ? -t.amount : 0;
                Fund to = t.toFund != null ? t.toFund : Fund.MONTHLY;
                long v = 0;
                if (t.fund == Fund.MONTHLY) v -= t.amount;
                if (to == Fund.MONTHLY) v += t.amount;
                return v;
            }
            default:
                return 0;
        }
    }
}
