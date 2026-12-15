package com.kshitij.accounttracker.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.kshitij.accounttracker.data.entity.Txn;

import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Follow-up review R15 (unknown remainder after a partial withdrawal) and R16 (same-day order). */
public class ReviewR13R16Test {
    private static final long R = 100;
    private static final LocalDate ASOF = LocalDate.parse("2026-07-01");

    private static Txn flow(long id, TxType type, long rupees, String date) {
        Txn t = new Txn();
        t.id = id;
        t.type = type;
        t.amount = rupees * R;
        t.date = LocalDate.parse(date);
        t.accountId = 1;
        t.fund = Fund.SAVINGS;
        t.holdingId = 90L;
        return t;
    }

    private static HoldingValue.Mark linked(long id, String date, long rupees, long txnId) {
        return new HoldingValue.Mark(id, LocalDate.parse(date), rupees * R, txnId, false);
    }

    private static HoldingValue.Mark unknownAfter(long id, String date, long txnId) {
        return new HoldingValue.Mark(id, LocalDate.parse(date), 0, txnId, true);
    }

    private static HoldingValue.Mark explicit(long id, String date, long rupees) {
        return new HoldingValue.Mark(id, LocalDate.parse(date), rupees * R);
    }

    private static HoldingValue.Result value(List<Txn> flows, List<HoldingValue.Mark> marks) {
        return HoldingValue.compute(0, flows, marks, ASOF, null);
    }

    // ------------------------------------------------------------------ R15

    /** ₹8,000 cost, grew to ₹15,000 unrecorded, ₹10,000 withdrawn, "only part, I don't know". */
    @Test
    public void partialWithdrawalWithUnknownRemainderIsUnknownNotZero() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), flow(2, TxType.REDEEM, 10_000, "2026-06-01"));
        HoldingValue.Result r = value(flows, Collections.singletonList(unknownAfter(1, "2026-06-01", 2)));
        assertTrue(r.unknown);
        assertEquals(LocalDate.parse("2026-06-01"), r.unknownSince);
        assertEquals(0, r.value); // flagged: never shown or added up as ₹0
        // Without the stored answer (a legacy entry) the old at-cost rule still applies.
        HoldingValue.Result legacy = value(flows, Collections.<HoldingValue.Mark>emptyList());
        assertFalse(legacy.unknown);
    }

    @Test
    public void aLaterValueClearsTheUnknown() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), flow(2, TxType.REDEEM, 10_000, "2026-06-01"));
        HoldingValue.Result later = value(flows, Arrays.asList(unknownAfter(1, "2026-06-01", 2), explicit(2, "2026-06-15", 5_000)));
        assertFalse(later.unknown);
        assertEquals(5_000 * R, later.value);
        // Same day: an explicit (end-of-day) value ranks after the marker, even if entered first.
        HoldingValue.Result sameDay = value(flows, Arrays.asList(explicit(1, "2026-06-01", 5_000), unknownAfter(2, "2026-06-01", 2)));
        assertFalse(sameDay.unknown);
        assertEquals(5_000 * R, sameDay.value);
    }

    @Test
    public void anEarlierSoundValueStillGivesAnEstimate() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), flow(2, TxType.REDEEM, 10_000, "2026-06-01"));
        HoldingValue.Result r = value(flows, Arrays.asList(explicit(1, "2026-05-01", 15_000), unknownAfter(2, "2026-06-01", 2)));
        assertFalse(r.unknown);
        assertEquals(5_000 * R, r.value);
        assertTrue(r.estimate);
    }

    @Test
    public void everythingIsAConfirmedZeroWithTheGain() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), flow(2, TxType.REDEEM, 10_000, "2026-06-01"));
        HoldingValue.Result r = value(flows, Collections.singletonList(linked(1, "2026-06-01", 0, 2)));
        assertFalse(r.unknown);
        assertEquals(0, r.value);
        assertEquals(2_000 * R, r.gain());
    }

    // ------------------------------------------------------------------ R16

    /** Exit at 11 AM (value 0 entered with it), reinvest ₹3,000 at 3 PM, same date. */
    @Test
    public void sameDayReinvestmentAfterAFullExitCounts() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"),
                flow(2, TxType.REDEEM, 10_000, "2026-06-01"), flow(3, TxType.INVEST, 3_000, "2026-06-01"));
        HoldingValue.Result r = value(flows, Collections.singletonList(linked(1, "2026-06-01", 0, 2)));
        assertEquals(3_000 * R, r.value);
        assertEquals(2_000 * R, r.gain());
    }

    @Test
    public void reinvestThenFullExitLeavesZero() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"),
                flow(2, TxType.INVEST, 3_000, "2026-06-01"), flow(3, TxType.REDEEM, 13_000, "2026-06-01"));
        HoldingValue.Result r = value(flows, Collections.singletonList(linked(1, "2026-06-01", 0, 3)));
        assertEquals(0, r.value);
        assertEquals(2_000 * R, r.gain());
    }

    /** Entered out of order (the reinvestment first), with the positions chosen explicitly. */
    @Test
    public void explicitAnswerBeatsEntryOrder() {
        Txn reinvest = flow(2, TxType.INVEST, 3_000, "2026-06-01");
        reinvest.daySeq = 2;                                   // placed after the exit
        Txn exit = flow(3, TxType.REDEEM, 10_000, "2026-06-01");
        exit.daySeq = 1;
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), reinvest, exit);
        HoldingValue.Result r = value(flows, Collections.singletonList(linked(1, "2026-06-01", 0, 3)));
        assertEquals(3_000 * R, r.value);
        // And the other way round: entered after, but it happened before the exit.
        Txn before = flow(4, TxType.INVEST, 3_000, "2026-06-01");
        before.daySeq = 1;                                     // placed before the exit
        Txn exit2 = flow(3, TxType.REDEEM, 13_000, "2026-06-01");
        exit2.daySeq = 2;
        HoldingValue.Result r2 = value(Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), exit2, before),
                Collections.singletonList(linked(1, "2026-06-01", 0, 3)));
        assertEquals(0, r2.value);
    }

    @Test
    public void endOfDayValueSupersedesWithoutCountingTwice() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"),
                flow(2, TxType.REDEEM, 10_000, "2026-06-01"), flow(3, TxType.INVEST, 3_000, "2026-06-01"));
        // The end-of-day value was entered BEFORE the withdrawal's own value: it still ranks last.
        HoldingValue.Result r = value(flows, Arrays.asList(explicit(1, "2026-06-01", 3_100), linked(2, "2026-06-01", 0, 2)));
        assertEquals(3_100 * R, r.value);
        assertEquals(0, r.flowsAfterMark);
        assertNull(r.unknownSince);
    }

    @Test
    public void explicitValuesKeepEndOfDayMeaning() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 10_000, "2026-01-01"), flow(2, TxType.INVEST, 1_000, "2026-02-01"));
        HoldingValue.Result r = value(flows, Collections.singletonList(explicit(1, "2026-02-01", 14_000)));
        assertEquals(14_000 * R, r.value);
        assertFalse(r.estimate);
    }

    /** A value typed in earlier that day doesn't outlive a full exit entered after it. */
    @Test
    public void explicitValueEnteredBeforeASameDayExitIsSuperseded() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), flow(2, TxType.REDEEM, 15_000, "2026-06-01"));
        HoldingValue.Mark morning = new HoldingValue.Mark(1, LocalDate.parse("2026-06-01"), 15_000 * R, null, false, 1_000L);
        HoldingValue.Mark exit = new HoldingValue.Mark(2, LocalDate.parse("2026-06-01"), 0, 2L, false, 2_000L);
        HoldingValue.Result r = value(flows, Arrays.asList(morning, exit));
        assertEquals(0, r.value);
        assertEquals(7_000 * R, r.gain());
        // Added after the exit, an explicit value supersedes it (end of day).
        HoldingValue.Mark evening = new HoldingValue.Mark(3, LocalDate.parse("2026-06-01"), 500 * R, null, false, 3_000L);
        assertEquals(500 * R, value(flows, Arrays.asList(morning, exit, evening)).value);
    }

    /** Two withdrawals with values on one day follow their stored positions, not entry order. */
    @Test
    public void twoSameDayWithdrawalsFollowTheAnswer() {
        Txn a = flow(10, TxType.REDEEM, 12_500, "2026-06-01"); // entered first, but happened last
        a.daySeq = 2;                                           // its stored position
        Txn b = flow(11, TxType.REDEEM, 1_000, "2026-06-01");
        b.daySeq = 1;
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01"), a, b);
        List<HoldingValue.Mark> marks = Arrays.asList(linked(1, "2026-06-01", 0, 10), linked(2, "2026-06-01", 12_000, 11));
        HoldingValue.Result r = value(flows, marks);
        assertFalse(r.unknown);
        assertEquals(0, r.value);                               // A (everything) is the last word
        assertEquals(5_500 * R, r.gain());
    }
}
