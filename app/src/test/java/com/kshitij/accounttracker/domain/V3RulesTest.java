package com.kshitij.accounttracker.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.kshitij.accounttracker.data.entity.Txn;

import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * v0.3 acceptance checks from the review (F01, F04, F06, I01, I02), with fixed dates and exact
 * paise. Pure Java: no Android, no database.
 */
public class V3RulesTest {
    private static final long R = 100; // paise per rupee

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    private static long idSeq = 1;

    private static Txn tx(TxType type, long rupees, String date, long acc, Fund fund) {
        Txn t = new Txn();
        t.id = idSeq++;
        t.type = type;
        t.amount = rupees * R;
        t.date = d(date);
        t.accountId = acc;
        t.fund = fund;
        return t;
    }

    private static Txn transfer(long rupees, String date, long from, Fund ff, long to, Fund tf) {
        Txn t = tx(TxType.TRANSFER, rupees, date, from, ff);
        t.toAccountId = to;
        t.toFund = tf;
        return t;
    }

    private static Txn held(TxType type, long rupees, String date, long acc, long person) {
        Txn t = tx(type, rupees, date, acc, type == TxType.HOLD_IN || type == TxType.HOLD_OUT ? Fund.HELD : Fund.SAVINGS);
        t.personId = person;
        return t;
    }

    // ------------------------------------------------------------------ F01 / I02: as-of balances

    @Test
    public void futureEntriesDontChangeTodaysBalance() {
        List<Txn> all = Arrays.asList(
                tx(TxType.ADJUST, 20_000, "2026-12-01", 1, Fund.MONTHLY),
                tx(TxType.EXPENSE, 5_000, "2026-12-20", 1, Fund.MONTHLY),
                tx(TxType.INCOME, 30_000, "2027-01-01", 1, Fund.MONTHLY));
        assertEquals(20_000 * R, new Ledger(all, d("2026-12-15")).accountTotal(1));
        assertEquals(15_000 * R, new Ledger(all, d("2026-12-20")).accountTotal(1));
        assertEquals(45_000 * R, new Ledger(all, d("2027-01-01")).accountTotal(1));
        // A correction to 20,000 on 15 Dec writes nothing: the difference is zero.
        long delta = 20_000 * R - new Ledger(all, d("2026-12-15")).balance(1, Fund.MONTHLY);
        assertEquals(0, delta);
    }

    @Test
    public void cycleStatsCountOnlyCompletedEntries() {
        List<Txn> all = Arrays.asList(
                tx(TxType.INCOME, 30_000, "2026-12-05", 1, Fund.MONTHLY),
                tx(TxType.EXPENSE, 2_000, "2026-12-10", 1, Fund.MONTHLY),
                tx(TxType.EXPENSE, 5_000, "2026-12-20", 1, Fund.MONTHLY));
        Cycle c = new Cycle(d("2026-12-05"), d("2027-01-04"));
        CycleStats s = CycleStats.compute(all, c, Collections.emptySet(), d("2026-12-15"));
        assertEquals(28_000 * R, s.left());
        assertEquals(new Ledger(all, d("2026-12-15")).fundTotal(Fund.MONTHLY), s.left());
        assertEquals(1, s.plannedCount);
        assertEquals(-5_000 * R, s.plannedMonthly);
    }

    @Test
    public void heldMoneyRaisesCashNotOwnMoney() {
        List<Txn> all = Arrays.asList(
                tx(TxType.ADJUST, 10_000, "2026-12-01", 1, Fund.SAVINGS),
                held(TxType.HOLD_IN, 1_000, "2026-12-02", 1, 7));
        Ledger l = new Ledger(all, d("2026-12-15"));
        assertEquals(11_000 * R, l.accountTotal(1));
        assertEquals(10_000 * R, l.accountOwn(1));
    }

    @Test
    public void internalTransfersConserveOwnCash() {
        List<Txn> all = Arrays.asList(
                tx(TxType.ADJUST, 10_000, "2026-12-01", 1, Fund.MONTHLY),
                tx(TxType.ADJUST, 2_000, "2026-12-01", 2, Fund.MONTHLY),
                transfer(500, "2026-12-03", 1, Fund.MONTHLY, 2, Fund.SAVINGS));
        Ledger l = new Ledger(all, d("2026-12-15"));
        assertEquals(12_000 * R, l.total());
        assertEquals(9_500 * R, l.accountTotal(1));
        assertEquals(2_500 * R, l.accountTotal(2));
        assertEquals(0, TxType.TRANSFER.totalEffect(500 * R));
    }

    // ------------------------------------------------------------------ I01: one validator

    private static final TxnValidator.Refs REFS = new TxnValidator.Refs() {
        @Override
        public boolean accountExists(long id) {
            return id == 1 || id == 2 || id == 3;
        }

        @Override
        public LocalDate accountClosedOn(long id) {
            return id == 3 ? d("2026-11-30") : null;
        }

        @Override
        public boolean personExists(long id) {
            return id == 7 || id == 8;
        }

        @Override
        public Long loanPerson(long loanId) {
            return loanId == 50 ? 7L : null;
        }

        @Override
        public boolean holdingExists(long id) {
            return id == 90;
        }

        @Override
        public String accountName(long id) {
            return "Acc" + id;
        }

        @Override
        public String personName(long id) {
            return "P" + id;
        }
    };

    private static void expectProblem(Runnable r) {
        try {
            r.run();
            fail("expected a Problem");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
    }

    @Test
    public void reducingAReceiptBelowWhatWasPaidOutIsRejected() {
        Txn in = held(TxType.HOLD_IN, 600, "2026-12-01", 1, 7);
        Txn out = held(TxType.HOLD_OUT, 400, "2026-12-02", 1, 7);
        List<Txn> rows = Arrays.asList(in, out);
        Txn smaller = in.copy();
        smaller.amount = 300 * R;
        expectProblem(() -> TxnValidator.checkHeld(rows, in, smaller, REFS));
        // Moving the receipt to another person leaves A at −400.
        Txn moved = in.copy();
        moved.personId = 8L;
        expectProblem(() -> TxnValidator.checkHeld(rows, in, moved, REFS));
        // Deleting it too.
        expectProblem(() -> TxnValidator.checkHeld(rows, in, null, REFS));
        // A second payout can't spend the same 200 twice.
        Txn second = held(TxType.HOLD_OUT, 300, "2026-12-03", 1, 7);
        second.id = 0;
        expectProblem(() -> TxnValidator.checkHeld(rows, null, second, REFS));
        // Within what's held, fine.
        Txn ok = held(TxType.HOLD_OUT, 200, "2026-12-03", 1, 7);
        ok.id = 0;
        TxnValidator.checkHeld(rows, null, ok, REFS);
        // Raising the receipt is fine.
        Txn bigger = in.copy();
        bigger.amount = 700 * R;
        TxnValidator.checkHeld(rows, in, bigger, REFS);
    }

    @Test
    public void shapeRules() {
        Txn closed = tx(TxType.EXPENSE, 10, "2026-12-01", 3, Fund.MONTHLY);
        closed.id = 0;
        expectProblem(() -> TxnValidator.checkShape(null, closed, REFS));
        TxnValidator.checkShape(null, closed, REFS, true); // history on a closed account is fine

        Txn zero = tx(TxType.EXPENSE, 0, "2026-12-01", 1, Fund.MONTHLY);
        expectProblem(() -> TxnValidator.checkShape(null, zero, REFS));

        Txn heldFund = tx(TxType.EXPENSE, 10, "2026-12-01", 1, Fund.HELD);
        expectProblem(() -> TxnValidator.checkShape(null, heldFund, REFS));

        Txn noHolding = tx(TxType.INVEST, 10, "2026-12-01", 1, Fund.MONTHLY);
        expectProblem(() -> TxnValidator.checkShape(null, noHolding, REFS));
        noHolding.holdingId = 90L;
        TxnValidator.checkShape(null, noHolding, REFS);

        Txn sameFund = transfer(10, "2026-12-01", 1, Fund.MONTHLY, 1, Fund.MONTHLY);
        expectProblem(() -> TxnValidator.checkShape(null, sameFund, REFS));

        Txn wrongLoan = tx(TxType.LEND, 10, "2026-12-01", 1, Fund.MONTHLY);
        wrongLoan.loanId = 50L;
        wrongLoan.personId = 8L;
        expectProblem(() -> TxnValidator.checkShape(null, wrongLoan, REFS));
        wrongLoan.personId = 7L;
        TxnValidator.checkShape(null, wrongLoan, REFS);
    }

    @Test
    public void restoreHistoryDependsOnDatesNotListOrder() {
        Txn in = held(TxType.HOLD_IN, 600, "2026-12-01", 1, 7);
        Txn out = held(TxType.HOLD_OUT, 400, "2026-12-02", 1, 7);
        assertTrue(TxnValidator.negativeHeld(Arrays.asList(out, in)).isEmpty());
        assertTrue(TxnValidator.negativeHeld(Arrays.asList(in, out)).isEmpty());
        // Paid out on the 1st, received on the 2nd: short on the 1st whatever the list order.
        Txn early = held(TxType.HOLD_OUT, 400, "2026-12-01", 1, 7);
        Txn late = held(TxType.HOLD_IN, 600, "2026-12-02", 1, 7);
        assertEquals(Long.valueOf(-400 * R), TxnValidator.negativeHeld(Arrays.asList(late, early)).get("7:1"));
        assertEquals(Long.valueOf(-400 * R), TxnValidator.negativeHeld(Arrays.asList(early, late)).get("7:1"));
    }

    // R1: a future receipt can't fund a payout today.
    @Test
    public void futureReceiptCantFundAPayoutToday() {
        Txn tomorrowIn = held(TxType.HOLD_IN, 600, "2026-12-16", 1, 7);
        List<Txn> rows = Collections.singletonList(tomorrowIn);
        Txn todayOut = held(TxType.HOLD_OUT, 400, "2026-12-15", 1, 7);
        todayOut.id = 0;
        expectProblem(() -> TxnValidator.checkHeld(rows, null, todayOut, REFS));
        // Paying out on or after the receipt's day is fine (same day nets off).
        Txn sameDay = held(TxType.HOLD_OUT, 400, "2026-12-16", 1, 7);
        sameDay.id = 0;
        TxnValidator.checkHeld(rows, null, sameDay, REFS);
    }

    // R1: moving a receipt later than its payout is rejected.
    @Test
    public void movingAReceiptAfterItsPayoutIsRejected() {
        Txn in = held(TxType.HOLD_IN, 600, "2026-12-01", 1, 7);
        Txn out = held(TxType.HOLD_OUT, 400, "2026-12-05", 1, 7);
        List<Txn> rows = Arrays.asList(in, out);
        Txn later = in.copy();
        later.date = d("2026-12-10");
        expectProblem(() -> TxnValidator.checkHeld(rows, in, later, REFS));
        Txn earlier = in.copy();
        earlier.date = d("2026-11-20");
        TxnValidator.checkHeld(rows, in, earlier, REFS);
    }

    @Test
    public void overlongNoteIsRefused() {
        Txn t = tx(TxType.EXPENSE, 10, "2026-12-01", 1, Fund.MONTHLY);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < TxnValidator.MAX_NOTE; i++) sb.append('x');
        t.note = sb.toString();
        TxnValidator.checkShape(null, t, REFS); // exactly at the limit: fine
        t.note = sb + "!";
        expectProblem(() -> TxnValidator.checkShape(null, t, REFS));
    }

    // ------------------------------------------------------------------ F06: closed-cycle repair

    private static final CycleCalculator CALC = new CycleCalculator(5, false, Collections.emptyList());

    /** Applies a planner result to an in-memory list, the way the repository does in the database. */
    private static void apply(List<Txn> rows, RolloverPlanner.Result r) {
        for (RolloverPlanner.Change c : r.changes) {
            if (c.isAdd()) {
                Txn t = c.proposed.copy();
                t.id = idSeq++;
                rows.add(t);
            } else if (c.isRemove()) {
                rows.remove(c.existing);
            } else {
                c.existing.amount = c.newAmount;
            }
        }
    }

    private static long sweepFor(List<Txn> rows, String cycleEnd, long acc) {
        for (Txn t : rows) if (t.isRollover() && t.cycleEnd.equals(d(cycleEnd)) && t.accountId == acc) return t.amount;
        return 0;
    }

    @Test
    public void backdatedExpenseCorrectsTheSweepAndRepeatingChangesNothing() {
        List<Txn> rows = new ArrayList<>(Arrays.asList(
                tx(TxType.INCOME, 10_000, "2026-12-05", 1, Fund.MONTHLY),
                tx(TxType.EXPENSE, 5_000, "2026-12-10", 1, Fund.MONTHLY)));
        List<Long> accounts = Collections.singletonList(1L);
        LocalDate today = d("2027-01-15");
        // Normal close of the December cycle.
        RolloverPlanner.Result first = RolloverPlanner.reconcile(rows, CALC, d("2026-12-05"), d("2026-12-04"),
                d("2026-12-04"), today, accounts, true);
        assertEquals(d("2027-01-04"), first.closedThrough);
        apply(rows, first);
        assertEquals(5_000 * R, sweepFor(rows, "2027-01-04", 1));

        // In January, a ₹2,000 December expense is added.
        rows.add(tx(TxType.EXPENSE, 2_000, "2026-12-20", 1, Fund.MONTHLY));
        RolloverPlanner.Result repair = RolloverPlanner.reconcile(rows, CALC, d("2026-12-20"), d("2027-01-04"),
                d("2026-12-04"), today, accounts, true);
        assertEquals(1, repair.changes.size());
        assertEquals(5_000 * R, repair.changes.get(0).oldAmount);
        assertEquals(3_000 * R, repair.changes.get(0).newAmount);
        apply(rows, repair);
        assertEquals(3_000 * R, sweepFor(rows, "2027-01-04", 1));
        assertEquals(0, new Ledger(rows, d("2027-01-04")).fundTotal(Fund.MONTHLY)); // Monthly not short

        // Repeating the repair changes nothing.
        assertTrue(RolloverPlanner.reconcile(rows, CALC, d("2026-12-20"), d("2027-01-04"),
                d("2026-12-04"), today, accounts, true).isEmpty());
        // Nor does a normal run.
        RolloverPlanner.Result again = RolloverPlanner.reconcile(rows, CALC, d("2027-01-05"), d("2027-01-04"),
                d("2026-12-04"), today, accounts, true);
        assertTrue(again.isEmpty());
        assertEquals(d("2027-01-04"), again.closedThrough);
    }

    @Test
    public void carryForwardMovesNothing() {
        List<Txn> rows = new ArrayList<>(Collections.singletonList(tx(TxType.INCOME, 10_000, "2026-12-05", 1, Fund.MONTHLY)));
        RolloverPlanner.Result r = RolloverPlanner.reconcile(rows, CALC, d("2026-12-05"), d("2026-12-04"),
                d("2026-12-04"), d("2027-01-15"), Collections.singletonList(1L), false);
        assertTrue(r.isEmpty());
        assertEquals(d("2027-01-04"), r.closedThrough);
    }

    @Test
    public void cardDebtOffsetsTheSweep() {
        Txn card = tx(TxType.ADJUST, 3_000, "2026-12-06", 2, Fund.MONTHLY);
        card.amount = -card.amount;
        List<Txn> rows = new ArrayList<>(Arrays.asList(tx(TxType.INCOME, 8_000, "2026-12-05", 1, Fund.MONTHLY), card));
        RolloverPlanner.Result r = RolloverPlanner.reconcile(rows, CALC, d("2026-12-05"), d("2026-12-04"),
                d("2026-12-04"), d("2027-01-15"), Arrays.asList(1L, 2L), true);
        apply(rows, r);
        assertEquals(5_000 * R, sweepFor(rows, "2027-01-04", 1));
        assertEquals(0, sweepFor(rows, "2027-01-04", 2));
    }

    @Test
    public void correctionSpanningTwoClosedCycles() {
        List<Txn> rows = new ArrayList<>(Arrays.asList(
                tx(TxType.INCOME, 10_000, "2026-12-05", 1, Fund.MONTHLY),
                tx(TxType.INCOME, 10_000, "2027-01-05", 1, Fund.MONTHLY)));
        List<Long> accounts = Collections.singletonList(1L);
        LocalDate today = d("2027-02-15");
        apply(rows, RolloverPlanner.reconcile(rows, CALC, d("2026-12-05"), d("2026-12-04"), d("2026-12-04"), today, accounts, true));
        assertEquals(10_000 * R, sweepFor(rows, "2027-01-04", 1));
        assertEquals(10_000 * R, sweepFor(rows, "2027-02-04", 1));

        rows.add(tx(TxType.EXPENSE, 12_000, "2026-12-10", 1, Fund.MONTHLY));
        RolloverPlanner.Result r = RolloverPlanner.reconcile(rows, CALC, d("2026-12-10"), d("2027-02-04"),
                d("2026-12-04"), today, accounts, true);
        assertEquals(2, r.changes.size());
        apply(rows, r);
        assertEquals(0, sweepFor(rows, "2027-01-04", 1));          // December ended 2,000 short: nothing to move
        assertEquals(8_000 * R, sweepFor(rows, "2027-02-04", 1));  // January makes up for it
        assertTrue(RolloverPlanner.reconcile(rows, CALC, d("2026-12-10"), d("2027-02-04"),
                d("2026-12-04"), today, accounts, true).isEmpty());
    }

    @Test
    public void cyclesBeforeTrackingStartedAreNeverTouched() {
        List<Txn> rows = new ArrayList<>(Arrays.asList(
                tx(TxType.INCOME, 10_000, "2026-11-05", 1, Fund.MONTHLY),
                tx(TxType.EXPENSE, 1_000, "2026-11-10", 1, Fund.MONTHLY)));
        // Tracking started after 4 Dec: the November cycle is never swept, even when repaired from November.
        RolloverPlanner.Result r = RolloverPlanner.reconcile(rows, CALC, d("2026-11-10"), d("2026-12-04"),
                d("2026-12-04"), d("2026-12-15"), Collections.singletonList(1L), true);
        assertTrue(r.isEmpty());
    }

    // ------------------------------------------------------------------ F04: valuations apart from flows

    private static Txn invest(long rupees, String date) {
        Txn t = tx(TxType.INVEST, rupees, date, 1, Fund.MONTHLY);
        t.holdingId = 90L;
        return t;
    }

    @Test
    public void correctingAPurchaseKeepsTheQuote() {
        Txn buy = invest(10_000, "2026-01-01");
        List<HoldingValue.Mark> marks = Collections.singletonList(new HoldingValue.Mark(1, d("2026-02-01"), 14_000 * R));
        HoldingValue.Result before = HoldingValue.compute(0, Collections.singletonList(buy), marks, d("2026-03-01"), null);
        assertEquals(14_000 * R, before.value);
        assertEquals(4_000 * R, before.gain());

        buy.amount = 9_000 * R; // corrected
        HoldingValue.Result after = HoldingValue.compute(0, Collections.singletonList(buy), marks, d("2026-03-01"), null);
        assertEquals(14_000 * R, after.value);
        assertEquals(9_000 * R, after.invested);
        assertEquals(5_000 * R, after.gain());
        assertFalse(after.estimate);

        // Deleting the purchase changes only the cost.
        HoldingValue.Result deleted = HoldingValue.compute(0, Collections.emptyList(), marks, d("2026-03-01"), null);
        assertEquals(14_000 * R, deleted.value);
        assertEquals(0, deleted.invested);
    }

    @Test
    public void laterFlowsAreAnEstimateOnTopOfTheQuote() {
        List<Txn> flows = Arrays.asList(invest(10_000, "2026-01-01"), invest(1_000, "2026-02-05"));
        List<HoldingValue.Mark> marks = Collections.singletonList(new HoldingValue.Mark(1, d("2026-02-01"), 14_000 * R));
        HoldingValue.Result r = HoldingValue.compute(0, flows, marks, d("2026-03-01"), null);
        assertEquals(15_000 * R, r.value);
        assertEquals(1_000 * R, r.flowsAfterMark);
        assertTrue(r.estimate);
    }

    @Test
    public void sameDayFlowIsCoveredByTheQuote() {
        List<Txn> flows = Arrays.asList(invest(10_000, "2026-01-01"), invest(1_000, "2026-02-01"));
        List<HoldingValue.Mark> marks = Collections.singletonList(new HoldingValue.Mark(1, d("2026-02-01"), 14_000 * R));
        HoldingValue.Result r = HoldingValue.compute(0, flows, marks, d("2026-03-01"), null);
        assertEquals(14_000 * R, r.value);
        assertFalse(r.estimate);
    }

    /** End-of-day semantics: every trade dated the quote's day is inside the quote. */
    @Test
    public void allTradesOnTheQuoteDayAreCoveredByIt() {
        List<Txn> flows = Arrays.asList(invest(10_000, "2026-01-01"), invest(1_000, "2026-02-01"), invest(500, "2026-02-01"));
        List<HoldingValue.Mark> marks = Collections.singletonList(new HoldingValue.Mark(1, d("2026-02-01"), 14_000 * R));
        HoldingValue.Result r = HoldingValue.compute(0, flows, marks, d("2026-03-01"), null);
        assertEquals(14_000 * R, r.value);
        assertEquals(11_500 * R, r.invested);
        assertEquals(0, r.flowsAfterMark);
    }

    // R2 (planner side): a backdated expense elsewhere changes the move of an account that has
    // since been closed. The planner reports it; the repository refuses such a change.
    @Test
    public void plannerReportsChangesToAnyAccountItTouches() {
        Txn salaryA = tx(TxType.INCOME, 1_000, "2026-11-05", 1, Fund.MONTHLY);
        List<Txn> rows = new ArrayList<>(Collections.singletonList(salaryA));
        List<Long> accounts = Arrays.asList(1L, 2L);
        LocalDate today = d("2026-12-10");
        apply(rows, RolloverPlanner.reconcile(rows, CALC, d("2026-11-05"), d("2026-11-04"), d("2026-11-04"), today, accounts, true));
        assertEquals(1_000 * R, sweepFor(rows, "2026-12-04", 1));
        rows.add(tx(TxType.EXPENSE, 400, "2026-11-30", 2, Fund.MONTHLY));
        RolloverPlanner.Result r = RolloverPlanner.reconcile(rows, CALC, d("2026-11-30"), d("2026-12-04"),
                d("2026-11-04"), today, accounts, true);
        assertEquals(1, r.changes.size());
        assertEquals(1L, r.changes.get(0).accountId); // account 1's move would change: refused if 1 is closed
        assertEquals(600 * R, r.changes.get(0).newAmount);
    }

    @Test
    public void latestApplicableQuoteWins() {
        List<HoldingValue.Mark> marks = Arrays.asList(
                new HoldingValue.Mark(1, d("2026-02-01"), 14_000 * R),
                new HoldingValue.Mark(2, d("2026-04-01"), 16_000 * R),
                new HoldingValue.Mark(3, d("2026-02-01"), 14_500 * R)); // same day, entered later
        HoldingValue.Result march = HoldingValue.compute(0, Collections.emptyList(), marks, d("2026-03-01"), null);
        assertEquals(14_500 * R, march.value);
        HoldingValue.Result may = HoldingValue.compute(0, Collections.emptyList(), marks, d("2026-05-01"), null);
        assertEquals(16_000 * R, may.value);
        HoldingValue.Result none = HoldingValue.compute(0, Collections.singletonList(invest(500, "2026-01-01")),
                marks, d("2026-01-15"), null);
        assertNull(none.mark);
        assertEquals(500 * R, none.value);
    }
}
