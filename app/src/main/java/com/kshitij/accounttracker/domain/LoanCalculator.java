package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Status of money lent to someone.
 *
 * <ul>
 *   <li><b>NONE</b>: they owe what you gave, minus what they returned.</li>
 *   <li><b>SIMPLE</b>: simple interest on the outstanding principal, day by day
 *       (rate stored per year; "2% per month" is stored as 24% per year). Each repayment pays
 *       the interest due first, then principal.</li>
 *   <li><b>FIXED</b>: a fixed extra amount agreed up front (lend ₹10,000, get ₹11,000 back).</li>
 * </ul>
 * Amounts are paise; interest is rounded to the paisa per period between events.
 */
public final class LoanCalculator {
    private LoanCalculator() {}

    public static final class Status {
        /** Everything given: opening principal + all LEND entries. */
        public long given;
        /** Everything received back. */
        public long repaid;
        /** Principal still outstanding. */
        public long principalLeft;
        /** Interest owed right now and not yet paid. */
        public long interestDue;
        /** Interest charged so far (paid or not). */
        public long interestCharged;
        /** Part of the repayments that was interest: your actual earnings. */
        public long interestReceived;

        public long totalDue() {
            return Math.max(0, principalLeft + interestDue);
        }

        /** Repaid more than owed. */
        public long overpaid() {
            long net = principalLeft + interestDue;
            return net < 0 ? -net : 0;
        }

        public boolean settled() {
            return principalLeft <= 0 && interestDue <= 0;
        }
    }

    private static final class Event {
        final LocalDate date;
        final long amount;
        final boolean out;

        Event(LocalDate date, long amount, boolean out) {
            this.date = date;
            this.amount = amount;
            this.out = out;
        }
    }

    /**
     * @param entries LEND / LEND_RETURN entries of this loan (any order)
     * @param asOf    interest is accrued up to this day
     */
    public static Status compute(Loan loan, List<Txn> entries, LocalDate asOf) {
        List<Event> events = new ArrayList<>();
        LocalDate start = loan.startDate != null ? loan.startDate : asOf;
        if (loan.openingPrincipal > 0) events.add(new Event(start, loan.openingPrincipal, true));
        for (Txn t : entries) {
            if (t.type == TxType.LEND) events.add(new Event(t.date, t.amount, true));
            else if (t.type == TxType.LEND_RETURN) events.add(new Event(t.date, t.amount, false));
        }
        // Money out before money in on the same day.
        events.sort((a, b) -> {
            int c = a.date.compareTo(b.date);
            if (c != 0) return c;
            return Boolean.compare(!a.out, !b.out);
        });

        Status s = new Status();
        String type = loan.interestType == null ? Loan.INTEREST_NONE : loan.interestType;
        if (Loan.INTEREST_FIXED.equals(type)) {
            for (Event e : events) {
                if (e.date.isAfter(asOf)) continue;
                if (e.out) s.given += e.amount;
                else s.repaid += e.amount;
            }
            s.interestCharged = s.given > 0 ? loan.fixedInterest : 0;
            // Repayments cover principal first, then the agreed extra.
            s.principalLeft = s.given - s.repaid;
            long paidTowardsInterest = Math.max(0, s.repaid - s.given);
            s.interestReceived = Math.min(paidTowardsInterest, s.interestCharged);
            s.interestDue = s.interestCharged - s.interestReceived;
            if (s.principalLeft < 0) {
                // The excess over principal went to interest; anything beyond that is overpayment.
                s.principalLeft = -(Math.max(0, paidTowardsInterest - s.interestCharged));
            }
            return s;
        }

        boolean simple = Loan.INTEREST_SIMPLE.equals(type) && loan.rateBp > 0;
        double dailyRate = simple ? loan.rateBp / 10_000.0 / 365.0 : 0;
        LocalDate last = null;
        long principal = 0;
        long interest = 0;
        for (Event e : events) {
            if (e.date.isAfter(asOf)) break;
            if (simple && last != null && principal > 0) {
                long days = accrualDays(last, e.date, loan.startDate);
                long accrued = Math.round(principal * dailyRate * days);
                interest += accrued;
                s.interestCharged += accrued;
            }
            last = e.date;
            if (e.out) {
                s.given += e.amount;
                principal += e.amount;
            } else {
                s.repaid += e.amount;
                long toInterest = Math.min(e.amount, Math.max(0, interest));
                interest -= toInterest;
                s.interestReceived += toInterest;
                principal -= (e.amount - toInterest);
            }
        }
        if (simple && last != null && principal > 0 && asOf.isAfter(last)) {
            long accrued = Math.round(principal * dailyRate * accrualDays(last, asOf, loan.startDate));
            interest += accrued;
            s.interestCharged += accrued;
        }
        s.principalLeft = principal;
        s.interestDue = interest;
        return s;
    }

    /**
     * Days of interest between two events, never counting days before the loan's
     * "interest counted from" date (so the user can start interest later than the money was given).
     */
    static long accrualDays(LocalDate from, LocalDate to, LocalDate interestFrom) {
        LocalDate start = (interestFrom != null && interestFrom.isAfter(from)) ? interestFrom : from;
        return Math.max(0, ChronoUnit.DAYS.between(start, to));
    }

    /** Annual basis points from a user-entered rate. */
    public static int toAnnualBp(double percent, boolean perMonth) {
        return (int) Math.round(percent * 100 * (perMonth ? 12 : 1));
    }
}
