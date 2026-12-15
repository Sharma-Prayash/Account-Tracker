package com.kshitij.accounttracker.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.kshitij.accounttracker.data.entity.Txn;

import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Review R17–R19: one effective order per investment and day, and estimates that stay unknown. */
public class ReviewR17R19Test {
    private static final long R = 100;
    private static final LocalDate ASOF = LocalDate.parse("2026-07-01");

    private static Txn flow(long id, TxType type, long rupees, String date, long seq) {
        Txn t = new Txn();
        t.id = id;
        t.type = type;
        t.amount = rupees * R;
        t.date = LocalDate.parse(date);
        t.accountId = 1;
        t.fund = Fund.SAVINGS;
        t.holdingId = 90L;
        t.daySeq = seq;
        return t;
    }

    private static HoldingValue.Mark linked(long id, String date, long rupees, long txnId) {
        return new HoldingValue.Mark(id, LocalDate.parse(date), rupees * R, txnId, false);
    }

    private static HoldingValue.Mark explicit(long id, String date, long rupees) {
        return new HoldingValue.Mark(id, LocalDate.parse(date), rupees * R);
    }

    private static HoldingValue.Result value(List<Txn> flows, List<HoldingValue.Mark> marks) {
        return HoldingValue.compute(0, flows, marks, ASOF, null);
    }

    // ------------------------------------------------------------------ R17

    /**
     * ₹8,000 invested; on one day +₹1,000 at 10 AM, everything withdrawn for ₹10,000 at noon,
     * +₹3,000 at 3 PM. Both purchases were ENTERED before the withdrawal (ids 2, 3 < 4); the
     * withdrawal was placed between them.
     */
    private static List<Txn> r17() {
        return new ArrayList<>(Arrays.asList(
                flow(1, TxType.INVEST, 8_000, "2026-01-01", 0),
                flow(2, TxType.INVEST, 1_000, "2026-06-01", 1),
                flow(3, TxType.INVEST, 3_000, "2026-06-01", 3),
                flow(4, TxType.REDEEM, 10_000, "2026-06-01", 2)));
    }

    @Test
    public void withdrawalBetweenTwoPurchases() {
        HoldingValue.Result r = value(r17(), Collections.singletonList(linked(1, "2026-06-01", 0, 4)));
        assertEquals(3_000 * R, r.value);
        assertEquals(1_000 * R, r.gain());
        assertFalse(r.unknown);
    }

    @Test
    public void equalAmountsAreTellApartByPosition() {
        List<Txn> flows = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01", 0),
                flow(2, TxType.INVEST, 1_000, "2026-06-01", 1), flow(3, TxType.INVEST, 1_000, "2026-06-01", 3),
                flow(4, TxType.REDEEM, 10_000, "2026-06-01", 2));
        assertEquals(1_000 * R, value(flows, Collections.singletonList(linked(1, "2026-06-01", 0, 4))).value);
    }

    @Test
    public void withdrawalFirstOrLast() {
        List<Txn> first = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01", 0),
                flow(4, TxType.REDEEM, 10_000, "2026-06-01", 1), flow(2, TxType.INVEST, 1_000, "2026-06-01", 2),
                flow(3, TxType.INVEST, 3_000, "2026-06-01", 3));
        assertEquals(4_000 * R, value(first, Collections.singletonList(linked(1, "2026-06-01", 0, 4))).value);
        List<Txn> last = Arrays.asList(flow(1, TxType.INVEST, 8_000, "2026-01-01", 0),
                flow(2, TxType.INVEST, 1_000, "2026-06-01", 1), flow(3, TxType.INVEST, 3_000, "2026-06-01", 2),
                flow(4, TxType.REDEEM, 10_000, "2026-06-01", 3));
        assertEquals(0, value(last, Collections.singletonList(linked(1, "2026-06-01", 0, 4))).value);
    }

    // ------------------------------------------------------------------ R18

    @Test
    public void undoingASecondWithdrawalRestoresTheValue() {
        List<Txn> flows = r17();
        List<HoldingValue.Mark> marks = new ArrayList<>(Collections.singletonList(linked(1, "2026-06-01", 0, 4)));
        flows.add(flow(5, TxType.REDEEM, 500, "2026-06-01", 4));      // last that day
        marks.add(linked(2, "2026-06-01", 2_500, 5));
        assertEquals(2_500 * R, value(flows, marks).value);
        // Undo: only that withdrawal and its value go; nothing else was rewritten.
        flows.remove(flows.size() - 1);
        marks.remove(marks.size() - 1);
        assertEquals(3_000 * R, value(flows, marks).value);
    }

    // ------------------------------------------------------------------ R19

    private static List<Txn> r19() {
        return new ArrayList<>(Arrays.asList(
                flow(1, TxType.INVEST, 8_000, "2026-01-01", 0),
                flow(2, TxType.REDEEM, 10_000, "2026-06-01", 0),
                flow(3, TxType.INVEST, 3_000, "2026-06-02", 0)));
    }

    @Test
    public void aDepositCantMakeAnUnknownValueKnown() {
        HoldingValue.Result r = value(r19(), Collections.singletonList(explicit(1, "2026-02-01", 8_000)));
        assertTrue(r.unknown);                       // 8,000 − 10,000 < 0: unknown from then on
        assertEquals(0, r.value);
        assertNull(r.unknownSince);                  // not a "don't know" answer: it was exhausted
        assertEquals(8_000 * R, r.mark.value);       // the last reliable value, for the explanation
        assertEquals(11_000 * R, r.invested);        // cash and cost are still recorded
        // Same with the explicit "I don't know what's left" answer.
        HoldingValue.Result answered = value(r19(), Arrays.asList(explicit(1, "2026-02-01", 8_000),
                new HoldingValue.Mark(2, LocalDate.parse("2026-06-01"), 0, 2L, true)));
        assertTrue(answered.unknown);
    }

    @Test
    public void aFreshValueResolvesItAndOnlyLaterFlowsChangeIt() {
        List<Txn> flows = r19();
        List<HoldingValue.Mark> marks = new ArrayList<>(Arrays.asList(explicit(1, "2026-02-01", 8_000),
                explicit(2, "2026-06-10", 8_000)));
        HoldingValue.Result fresh = value(flows, marks);
        assertFalse(fresh.unknown);
        assertEquals(8_000 * R, fresh.value);       // the ₹3,000 on 2 June is inside the new value
        assertFalse(fresh.estimate);
        flows.add(flow(4, TxType.INVEST, 1_000, "2026-06-20", 0));
        HoldingValue.Result later = value(flows, marks);
        assertEquals(9_000 * R, later.value);
        assertTrue(later.estimate);
    }

    @Test
    public void aSoundBasisKeepsItsEstimate() {
        HoldingValue.Result r = value(r19(), Collections.singletonList(explicit(1, "2026-02-01", 15_000)));
        assertFalse(r.unknown);
        assertEquals(8_000 * R, r.value);           // 15,000 − 10,000 + 3,000
        assertTrue(r.estimate);
    }

    @Test
    public void aConfirmedFullExitResolvesIt() {
        List<Txn> flows = r19();
        flows.add(flow(4, TxType.REDEEM, 2_000, "2026-06-05", 0));
        HoldingValue.Result r = value(flows, Arrays.asList(explicit(1, "2026-02-01", 8_000), linked(2, "2026-06-05", 0, 4)));
        assertFalse(r.unknown);
        assertEquals(0, r.value);
    }
}
