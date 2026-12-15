package com.kshitij.accounttracker.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.HoldingValue;
import com.kshitij.accounttracker.domain.RolloverPlanner;
import com.kshitij.accounttracker.domain.TxType;

import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Follow-up review R8–R12: the pure-Java parts (planner, cycle policy, investment value). */
public class ReviewR8R12Test {
    private static final long R = 100;
    private static final long SALARY_CAT = 7;
    private static final Set<Long> SALARY = new HashSet<>(Collections.singletonList(SALARY_CAT));
    private static long idSeq = 1;

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static Txn tx(TxType type, long rupees, String date, long acc) {
        Txn t = new Txn();
        t.id = idSeq++;
        t.type = type;
        t.amount = rupees * R;
        t.date = d(date);
        t.accountId = acc;
        t.fund = Fund.MONTHLY;
        return t;
    }

    private static Txn salary(String date) {
        Txn t = tx(TxType.INCOME, 50_000, date, 1);
        t.categoryId = SALARY_CAT;
        return t;
    }

    private static CycleCalculator calc(List<Txn> rows, LocalDate asOf) {
        return new CycleCalculator(1, true, Snapshot.salaryDates(rows, SALARY, asOf));
    }

    // ------------------------------------------------------------------ R8

    /**
     * Why the pending date must be stored: once the ₹400 instalment is in, a later run that starts
     * from the normal position (1 Dec) no longer sees anything to correct. Only a run starting from
     * the stored day (30 Nov) finds the ₹1,000 → ₹600 correction.
     */
    @Test
    public void onlyAStartFromThePendingDayFindsTheCorrection() {
        CycleCalculator fixed = new CycleCalculator(5, false, Collections.<LocalDate>emptyList());
        List<Txn> rows = new ArrayList<>(Collections.singletonList(tx(TxType.INCOME, 1_000, "2026-11-05", 1)));
        List<Long> accounts = Arrays.asList(1L, 2L);
        LocalDate today = d("2026-12-10");
        RolloverPlanner.Result first = RolloverPlanner.reconcile(rows, fixed, d("2026-11-05"), d("2026-11-04"),
                d("2026-11-04"), today, accounts, true);
        for (RolloverPlanner.Change ch : first.changes) {
            Txn t = ch.proposed.copy();
            t.id = idSeq++;
            rows.add(t);
        }
        rows.add(tx(TxType.EXPENSE, 400, "2026-11-30", 2)); // posted later, November-dated

        RolloverPlanner.Result normal = RolloverPlanner.reconcile(rows, fixed, d("2026-12-05"), d("2026-12-04"),
                d("2026-11-04"), today, accounts, true);
        assertTrue("a normal run misses it", normal.isEmpty());

        RolloverPlanner.Result pending = RolloverPlanner.reconcile(rows, fixed, d("2026-11-30"), d("2026-12-04"),
                d("2026-11-04"), today, accounts, true);
        assertEquals(1, pending.changes.size());
        assertEquals(1_000 * R, pending.changes.get(0).oldAmount);
        assertEquals(600 * R, pending.changes.get(0).newAmount);
    }

    // ------------------------------------------------------------------ R9

    @Test
    public void plannedSalaryDoesntMoveTodaysCycle() {
        List<Txn> rows = Collections.singletonList(salary("2026-12-04"));
        LocalDate today = d("2026-12-02");
        assertEquals(d("2026-12-01"), calc(rows, today).cycleFor(today).start);
        // Before the fix (future dates counted) the same day landed in a cycle starting 1 November.
        CycleCalculator old = new CycleCalculator(1, true, Collections.singletonList(d("2026-12-04")));
        assertEquals(d("2026-11-01"), old.cycleFor(today).start);
        // Cancelling the planned salary changes nothing either.
        assertEquals(d("2026-12-01"), calc(Collections.<Txn>emptyList(), today).cycleFor(today).start);
    }

    @Test
    public void receivedSalaryStartsTheCycleWithNoOverlap() {
        List<Txn> rows = Collections.singletonList(salary("2026-12-04"));
        LocalDate payday = d("2026-12-04");
        CycleCalculator c = calc(rows, payday);
        Cycle now = c.cycleFor(payday);
        Cycle before = c.cycleFor(d("2026-12-02"));
        assertEquals(d("2026-12-04"), now.start);
        assertEquals(d("2026-12-03"), before.end);
        assertEquals(before.end.plusDays(1), now.start); // no day belongs to two cycles
        assertEquals(before.start, c.previous(now).start);
    }

    @Test
    public void unconfirmedAutomaticSalaryDoesntCountUntilConfirmed() {
        Txn auto = salary("2026-11-29");
        auto.flags = Txn.FLAG_UNVERIFIED;
        List<Txn> rows = Collections.singletonList(auto);
        LocalDate today = d("2026-12-02");
        assertEquals(d("2026-12-01"), calc(rows, today).cycleFor(today).start);
        assertFalse(calc(rows, today).startConfirmed(d("2026-12-01")));
        auto.flags = 0; // "It happened"
        assertEquals(d("2026-11-29"), calc(rows, today).cycleFor(today).start);
    }

    @Test
    public void salaryOutsideTheWindowIsIgnoredEverywhere() {
        List<Txn> rows = Collections.singletonList(salary("2026-12-12"));
        LocalDate today = d("2026-12-15");
        assertEquals(d("2026-12-01"), calc(rows, today).cycleFor(today).start);
    }

    // ------------------------------------------------------------------ R10

    private static Txn flow(TxType type, long rupees, String date) {
        Txn t = tx(type, rupees, date, 1);
        t.holdingId = 90L;
        return t;
    }

    @Test
    public void fullProfitableWithdrawalWithClosingValueIsZeroWithRealisedGain() {
        List<Txn> flows = Arrays.asList(flow(TxType.INVEST, 8_000, "2026-01-01"), flow(TxType.REDEEM, 10_000, "2026-06-01"));
        List<HoldingValue.Mark> marks = Arrays.asList(
                new HoldingValue.Mark(1, d("2026-02-01"), 8_000 * R),  // the earlier value stays in history
                new HoldingValue.Mark(2, d("2026-06-01"), 0));         // "Everything" withdrawn
        HoldingValue.Result r = HoldingValue.compute(0, flows, marks, d("2026-07-01"), null);
        assertFalse(r.unknown);
        assertEquals(0, r.value);
        assertEquals(2_000 * R, r.gain());
    }

    @Test
    public void realisedGainUsesTheCostNotTheOldValue() {
        List<Txn> flows = Arrays.asList(flow(TxType.INVEST, 6_000, "2026-01-01"), flow(TxType.REDEEM, 10_000, "2026-06-01"));
        List<HoldingValue.Mark> marks = Arrays.asList(
                new HoldingValue.Mark(1, d("2026-02-01"), 8_000 * R),
                new HoldingValue.Mark(2, d("2026-06-01"), 0));
        assertEquals(4_000 * R, HoldingValue.compute(0, flows, marks, d("2026-07-01"), null).gain());
    }

    @Test
    public void withdrawalBeyondTheOldValueIsUnknownNotNegative() {
        List<Txn> flows = Arrays.asList(flow(TxType.INVEST, 8_000, "2026-01-01"), flow(TxType.REDEEM, 10_000, "2026-06-01"));
        List<HoldingValue.Mark> marks = Collections.singletonList(new HoldingValue.Mark(1, d("2026-02-01"), 8_000 * R));
        HoldingValue.Result r = HoldingValue.compute(0, flows, marks, d("2026-07-01"), null);
        assertTrue(r.unknown);
        assertEquals(0, r.value); // never negative, and flagged so totals leave it out
        assertTrue(r.estimate);
    }

    @Test
    public void partialWithdrawalWithinTheOldValueIsStillAnEstimate() {
        List<Txn> flows = Arrays.asList(flow(TxType.INVEST, 8_000, "2026-01-01"), flow(TxType.REDEEM, 3_000, "2026-06-01"));
        List<HoldingValue.Mark> marks = Collections.singletonList(new HoldingValue.Mark(1, d("2026-02-01"), 8_000 * R));
        HoldingValue.Result r = HoldingValue.compute(0, flows, marks, d("2026-07-01"), null);
        assertFalse(r.unknown);
        assertEquals(5_000 * R, r.value);
        assertTrue(r.estimate);
    }

    @Test
    public void sameDayClosingValueCoversTheWithdrawal() {
        List<Txn> flows = Arrays.asList(flow(TxType.INVEST, 8_000, "2026-01-01"), flow(TxType.REDEEM, 3_000, "2026-06-01"));
        List<HoldingValue.Mark> marks = Arrays.asList(
                new HoldingValue.Mark(1, d("2026-02-01"), 8_000 * R),
                new HoldingValue.Mark(2, d("2026-06-01"), 6_500 * R)); // what's left, entered with it
        HoldingValue.Result r = HoldingValue.compute(0, flows, marks, d("2026-07-01"), null);
        assertEquals(6_500 * R, r.value);
        assertEquals(0, r.flowsAfterMark);
        assertFalse(r.estimate);
        // Undo (the withdrawal and its value deleted): back to the earlier value.
        HoldingValue.Result undone = HoldingValue.compute(0, flows.subList(0, 1),
                marks.subList(0, 1), d("2026-07-01"), null);
        assertEquals(8_000 * R, undone.value);
    }
}
