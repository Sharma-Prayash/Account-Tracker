package com.kshitij.accounttracker.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.kshitij.accounttracker.data.entity.Txn;

import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * R20: a partial withdrawal ("I don't know what's left") equal to the last value must not turn
 * into a known ₹0. Previous value ₹8,000 (cost ₹8,000) in every case.
 */
public class ReviewR20Test {
    private static final long R = 100;
    private static final LocalDate ASOF = LocalDate.parse("2026-07-01");
    private static final long WITHDRAWAL_ID = 2;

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

    private static List<Txn> flows(long withdrawn) {
        return new ArrayList<>(Arrays.asList(
                flow(1, TxType.INVEST, 8_000, "2026-01-01"),
                flow(WITHDRAWAL_ID, TxType.REDEEM, withdrawn, "2026-06-01")));
    }

    private static List<HoldingValue.Mark> marks(HoldingValue.Mark withWithdrawal) {
        List<HoldingValue.Mark> out = new ArrayList<>();
        out.add(new HoldingValue.Mark(1, LocalDate.parse("2026-02-01"), 8_000 * R)); // last recorded value
        if (withWithdrawal != null) out.add(withWithdrawal);
        return out;
    }

    private static HoldingValue.Mark unknownLeft() {
        return new HoldingValue.Mark(2, LocalDate.parse("2026-06-01"), 0, WITHDRAWAL_ID, true);
    }

    private static HoldingValue.Mark left(long rupees) {
        return new HoldingValue.Mark(2, LocalDate.parse("2026-06-01"), rupees * R, WITHDRAWAL_ID, false);
    }

    private static HoldingValue.Result value(List<Txn> f, List<HoldingValue.Mark> m) {
        return HoldingValue.compute(0, f, m, ASOF, null);
    }

    @Test
    public void t01_partialUnknownEqualToTheValueIsUnknown() {
        HoldingValue.Result r = value(flows(8_000), marks(unknownLeft()));
        assertTrue(r.unknown);
        assertEquals(0, r.value);                       // flagged: never shown or totalled as ₹0
        assertTrue(r.estimate);
        assertEquals(LocalDate.parse("2026-06-01"), r.unknownSince);
        assertEquals(8_000 * R, r.mark.value);          // the last reliable value, for the explanation
    }

    @Test
    public void t02_completeWithdrawalIsAConfirmedZero() {
        HoldingValue.Result r = value(flows(8_000), marks(left(0)));
        assertFalse(r.unknown);
        assertEquals(0, r.value);
        assertEquals(0, r.gain());
    }

    @Test
    public void t03_partialUnknownBeyondTheValueIsUnknown() {
        HoldingValue.Result r = value(flows(10_000), marks(unknownLeft()));
        assertTrue(r.unknown);
        assertEquals(0, r.value);
    }

    @Test
    public void t04_partialUnknownWithinTheValueIsAnEstimate() {
        HoldingValue.Result r = value(flows(6_000), marks(unknownLeft()));
        assertFalse(r.unknown);
        assertEquals(2_000 * R, r.value);
        assertTrue(r.estimate);
    }

    @Test
    public void t05_partialWithAKnownRemainder() {
        HoldingValue.Result r = value(flows(8_000), marks(left(7_000)));
        assertFalse(r.unknown);
        assertEquals(7_000 * R, r.value);
        assertFalse(r.estimate);
        assertEquals(7_000 * R, r.gain());              // 7,000 + 8,000 out − 8,000 in
    }

    @Test
    public void t06_aLaterDepositDoesntResolveIt() {
        List<Txn> f = flows(8_000);
        f.add(flow(3, TxType.INVEST, 3_000, "2026-06-10"));
        HoldingValue.Result r = value(f, marks(unknownLeft()));
        assertTrue(r.unknown);
        assertEquals(11_000 * R, r.invested);           // the deposit is still recorded
    }

    @Test
    public void t07_aFreshValueResolvesIt() {
        List<HoldingValue.Mark> m = marks(unknownLeft());
        m.add(new HoldingValue.Mark(3, LocalDate.parse("2026-06-15"), 7_000 * R));
        HoldingValue.Result r = value(flows(8_000), m);
        assertFalse(r.unknown);
        assertEquals(7_000 * R, r.value);
        assertFalse(r.estimate);
    }

    @Test
    public void t08_deletingTheWithdrawalRestoresTheValue() {
        // Deleting the withdrawal also deletes the marker entered with it (Repository.deleteTxn).
        List<Txn> f = flows(8_000);
        f.remove(1);
        HoldingValue.Result r = value(f, marks(null));
        assertFalse(r.unknown);
        assertEquals(8_000 * R, r.value);
        assertFalse(r.estimate);
    }
}
