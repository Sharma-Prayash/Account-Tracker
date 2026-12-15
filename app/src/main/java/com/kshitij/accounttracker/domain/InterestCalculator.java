package com.kshitij.accounttracker.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Estimates the value of deposits that compound at a fixed annual rate (RD/FD quarterly, as Indian
 * banks do; PPF yearly). It's an estimate: banks round per quarter and TDS isn't modelled.
 */
public final class InterestCalculator {
    private InterestCalculator() {}

    public static final class Deposit {
        public final LocalDate date;
        public final long amount;

        public Deposit(LocalDate date, long amount) {
            this.date = date;
            this.amount = amount;
        }
    }

    /**
     * @param rateBp          annual rate in basis points (7.25% = 725)
     * @param timesPerYear    compounding periods per year (4 = quarterly)
     */
    public static long valueAt(List<Deposit> deposits, int rateBp, int timesPerYear, LocalDate on) {
        double r = rateBp / 10_000.0;
        double total = 0;
        for (Deposit d : deposits) {
            if (d.date.isAfter(on)) continue;
            double years = ChronoUnit.DAYS.between(d.date, on) / 365.0;
            total += d.amount * Math.pow(1 + r / timesPerYear, timesPerYear * years);
        }
        return Math.round(total);
    }

    /**
     * Maturity value of an RD that is still running: past deposits plus the {@code futureCount}
     * remaining monthly instalments of {@code instalment} from {@code nextDue}.
     */
    public static long rdMaturity(List<Deposit> past, long instalment, LocalDate nextDue, int futureCount,
                                  int anchorDay, int rateBp, LocalDate maturity) {
        java.util.ArrayList<Deposit> all = new java.util.ArrayList<>(past);
        LocalDate d = nextDue;
        for (int i = 0; i < futureCount && !d.isAfter(maturity); i++) {
            all.add(new Deposit(d, instalment));
            d = Recurrence.next(d, Freq.MONTHLY, anchorDay);
        }
        return valueAt(all, rateBp, 4, maturity);
    }
}
