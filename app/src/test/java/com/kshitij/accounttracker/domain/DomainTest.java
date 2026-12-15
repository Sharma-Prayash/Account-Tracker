package com.kshitij.accounttracker.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Txn;

import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Pure-Java checks of the money logic (no Android, no device). */
public class DomainTest {

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static Txn tx(TxType type, long amount, String date, long acc, Fund fund) {
        Txn t = new Txn();
        t.type = type;
        t.amount = amount;
        t.date = d(date);
        t.accountId = acc;
        t.fund = fund;
        return t;
    }

    // ---------------------------------------------------------------- cycles

    @Test
    public void nominalCycle() {
        CycleCalculator c = new CycleCalculator(5, true, Collections.emptyList());
        Cycle x = c.cycleFor(d("2026-12-15"));
        assertEquals(d("2026-12-05"), x.start);
        assertEquals(d("2027-01-04"), x.end);
        assertEquals(d("2026-11-05"), c.cycleFor(d("2026-12-04")).start);
    }

    @Test
    public void earlySalaryStartsCycleEarly() {
        CycleCalculator c = new CycleCalculator(5, true, Arrays.asList(d("2026-12-03")));
        assertEquals(d("2026-12-03"), c.cycleFor(d("2026-12-03")).start);
        assertEquals(d("2026-12-02"), c.cycleFor(d("2026-12-02")).end);
    }

    @Test
    public void lateSalaryKeepsPreviousCycleOpen() {
        CycleCalculator c = new CycleCalculator(5, true, Arrays.asList(d("2026-12-08")));
        // 5th–7th still belong to the November cycle; the new one starts on the 8th.
        Cycle nov = c.cycleFor(d("2026-12-06"));
        assertEquals(d("2026-11-05"), nov.start);
        assertEquals(d("2026-12-07"), nov.end);
        assertEquals(d("2026-12-08"), c.cycleFor(d("2026-12-08")).start);
        assertEquals(nov, c.previous(c.cycleFor(d("2026-12-20"))));
    }

    @Test
    public void cyclesAreContiguousAcrossAYear() {
        CycleCalculator c = new CycleCalculator(5, true,
                Arrays.asList(d("2026-01-03"), d("2026-02-09"), d("2026-04-05"), d("2026-06-11"), d("2026-09-01")));
        Cycle x = c.cycleFor(d("2026-01-01"));
        for (int i = 0; i < 14; i++) {
            Cycle n = c.next(x);
            assertEquals(x.end.plusDays(1), n.start);
            x = n;
        }
    }

    @Test
    public void rolloverWaitsWhileSalaryCanStillArrive() {
        CycleCalculator noSalary = new CycleCalculator(5, true, Collections.emptyList());
        Cycle nov = noSalary.cycleFor(d("2026-11-20"));
        assertFalse(noSalary.endIsFinal(nov, d("2026-12-07")));
        assertTrue(noSalary.endIsFinal(nov, d("2026-12-12")));
        CycleCalculator paid = new CycleCalculator(5, true, Arrays.asList(d("2026-12-06")));
        assertTrue(paid.endIsFinal(paid.cycleFor(d("2026-11-20")), d("2026-12-06")));
    }

    // ---------------------------------------------------------------- funds and cycle stats

    @Test
    public void leftEqualsMonthlyBalanceWithNewEntryTypes() {
        List<Txn> t = new ArrayList<>();
        t.add(tx(TxType.ADJUST, 2_000_00, "2026-11-10", 1, Fund.MONTHLY));
        t.add(tx(TxType.ADJUST, 200_000_00, "2026-11-10", 1, Fund.SAVINGS));
        t.add(tx(TxType.INCOME, 60_000_00, "2026-12-05", 1, Fund.MONTHLY));
        t.add(tx(TxType.EXPENSE, 5_000_00, "2026-12-06", 1, Fund.MONTHLY));
        t.add(tx(TxType.LEND, 3_000_00, "2026-12-07", 1, Fund.MONTHLY));
        t.add(tx(TxType.LEND_RETURN, 1_000_00, "2026-12-09", 1, Fund.MONTHLY));
        t.add(tx(TxType.HOLD_IN, 10_000_00, "2026-12-10", 1, Fund.HELD));
        t.add(tx(TxType.HOLD_MARK, 7_000_00, "2026-12-10", 1, Fund.SAVINGS));
        t.add(tx(TxType.HOLD_MARK, 500_00, "2026-12-11", 1, Fund.MONTHLY));
        t.add(tx(TxType.HOLD_OUT, 4_000_00, "2026-12-12", 1, Fund.HELD));
        t.add(tx(TxType.HOLD_RELEASE, 1_000_00, "2026-12-13", 1, Fund.MONTHLY));
        Cycle c = new Cycle(d("2026-12-05"), d("2027-01-04"));
        CycleStats st = CycleStats.compute(t, c, Collections.emptySet());
        Ledger end = new Ledger(t, c.end);
        assertEquals(end.fundTotal(Fund.MONTHLY), st.left());
        assertEquals(3_000_00, st.lent);
        assertEquals(1_000_00, st.loanReturns);
        // Held: +10,000 in, +7,000 and +500 marked, -4,000 out, -1,000 released.
        assertEquals(12_500_00, end.balance(1, Fund.HELD));
        assertEquals(193_000_00, end.balance(1, Fund.SAVINGS));
        // Grand total moves only with money that entered or left the account.
        long expectedTotal = 2_000_00 + 200_000_00 + 60_000_00 - 5_000_00 - 3_000_00 + 1_000_00 + 10_000_00 - 4_000_00;
        assertEquals(expectedTotal, end.total());
        assertEquals(expectedTotal - 12_500_00, end.accountOwn(1));
    }

    // ---------------------------------------------------------------- loans

    private static Loan loan(String type, int rateBp, long fixed) {
        Loan l = new Loan();
        l.interestType = type;
        l.rateBp = rateBp;
        l.fixedInterest = fixed;
        l.startDate = d("2026-01-01");
        return l;
    }

    private static Txn lend(TxType type, long amount, String date) {
        Txn t = tx(type, amount, date, 1, Fund.MONTHLY);
        t.loanId = 1L;
        t.personId = 1L;
        return t;
    }

    @Test
    public void interestFreeLoan() {
        LoanCalculator.Status s = LoanCalculator.compute(loan(Loan.INTEREST_NONE, 0, 0),
                Arrays.asList(lend(TxType.LEND, 10_000_00, "2026-01-01"), lend(TxType.LEND_RETURN, 4_000_00, "2026-03-01")),
                d("2026-12-31"));
        assertEquals(6_000_00, s.totalDue());
        assertEquals(0, s.interestDue);
    }

    @Test
    public void simpleInterestPaysInterestFirst() {
        // ₹10,000 at 12% a year for 365 days = ₹1,200 interest.
        Loan l = loan(Loan.INTEREST_SIMPLE, 1200, 0);
        LoanCalculator.Status s = LoanCalculator.compute(l,
                Collections.singletonList(lend(TxType.LEND, 10_000_00, "2026-01-01")), d("2027-01-01"));
        assertEquals(1_200_00, s.interestDue);
        assertEquals(11_200_00, s.totalDue());
        // Repay ₹1,500 after a year: ₹1,200 clears interest, ₹300 reduces principal.
        s = LoanCalculator.compute(l, Arrays.asList(lend(TxType.LEND, 10_000_00, "2026-01-01"),
                lend(TxType.LEND_RETURN, 1_500_00, "2027-01-01")), d("2027-01-01"));
        assertEquals(1_200_00, s.interestReceived);
        assertEquals(9_700_00, s.principalLeft);
        assertEquals(0, s.interestDue);
    }

    @Test
    public void monthlyRateConvertsToAnnual() {
        assertEquals(2400, LoanCalculator.toAnnualBp(2, true));
        assertEquals(1200, LoanCalculator.toAnnualBp(12, false));
    }

    @Test
    public void openingPrincipalCountsWithoutAnEntry() {
        Loan l = loan(Loan.INTEREST_NONE, 0, 0);
        l.openingPrincipal = 5_000_00;
        assertEquals(5_000_00, LoanCalculator.compute(l, Collections.emptyList(), d("2026-06-01")).totalDue());
    }

    @Test
    public void fixedInterestLoan() {
        Loan l = loan(Loan.INTEREST_FIXED, 0, 1_000_00);
        List<Txn> e = new ArrayList<>();
        e.add(lend(TxType.LEND, 10_000_00, "2026-01-01"));
        assertEquals(11_000_00, LoanCalculator.compute(l, e, d("2026-06-01")).totalDue());
        e.add(lend(TxType.LEND_RETURN, 10_500_00, "2026-05-01"));
        LoanCalculator.Status s = LoanCalculator.compute(l, e, d("2026-06-01"));
        assertEquals(500_00, s.totalDue());
        assertEquals(500_00, s.interestReceived);
        e.add(lend(TxType.LEND_RETURN, 700_00, "2026-05-20"));
        s = LoanCalculator.compute(l, e, d("2026-06-01"));
        assertEquals(0, s.totalDue());
        assertEquals(200_00, s.overpaid());
    }

    // ---------------------------------------------------------------- money & recurrence basics

    @Test
    public void indianGrouping() {
        assertEquals("1,23,45,678.90", Money.plain(1_23_45_678_90L));
        assertEquals(123450, Money.parse("1,234.5"));
    }

    @Test
    public void monthEndAnchorDoesNotDrift() {
        LocalDate x = Recurrence.firstDue(d("2026-01-31"), Freq.MONTHLY, 31);
        x = Recurrence.next(x, Freq.MONTHLY, 31);
        assertEquals(d("2026-02-28"), x);
        assertEquals(d("2026-03-31"), Recurrence.next(x, Freq.MONTHLY, 31));
    }
}
