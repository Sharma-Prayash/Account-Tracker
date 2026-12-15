package com.kshitij.accounttracker.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.TxType;

import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** The one-time v0.2 → v0.3 data upgrade: links, flags and carried-over values, never amounts. */
public class DataUpgradeTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-12-15");

    private static Txn tx(long id, TxType type, long amount, String date) {
        Txn t = new Txn();
        t.id = id;
        t.type = type;
        t.amount = amount;
        t.date = LocalDate.parse(date);
        t.accountId = 1;
        t.fund = Fund.MONTHLY;
        return t;
    }

    private static FinanceConfig cfg(String lastClosed) {
        FinanceConfig c = new FinanceConfig();
        c.cycleStartDay = 5;
        c.salaryDriven = false;
        c.lastClosedEnd = lastClosed == null ? null : LocalDate.parse(lastClosed);
        return c;
    }

    @Test
    public void linksOldRolloversFlagsTheRestAndNeverChangesAmounts() {
        Txn sweep = tx(1, TxType.TRANSFER, 5_000_00, "2026-12-04");
        sweep.system = true;
        sweep.toAccountId = 1L;
        sweep.toFund = Fund.SAVINGS;
        sweep.note = "Unspent from cycle 5 Nov – 4 Dec 2026 moved to savings";
        Txn odd = tx(2, TxType.TRANSFER, 100_00, "2026-12-04");
        odd.system = true;
        odd.toAccountId = 2L;
        odd.toFund = Fund.MONTHLY;
        Txn future = tx(3, TxType.EXPENSE, 250_00, "2026-12-20");
        Txn opening = tx(4, TxType.ADJUST, 1_000_00, "2026-11-01");
        opening.system = true;
        List<Txn> rows = new ArrayList<>(Arrays.asList(sweep, odd, future, opening));
        FinanceConfig c = cfg("2026-12-04");

        DataUpgrade.Report rep = DataUpgrade.upgradeRows(rows, Collections.emptyList(), Collections.emptyList(),
                new HashSet<>(), Collections.emptyList(), c, TODAY, new ArrayList<>());

        assertEquals(LocalDate.parse("2026-12-04"), sweep.cycleEnd);
        assertNull(odd.cycleEnd);
        assertTrue(odd.has(Txn.FLAG_REVIEW_LEGACY));
        assertTrue(future.has(Txn.FLAG_REVIEW_FUTURE));
        assertEquals(0, opening.flags);
        assertNull(opening.cycleEnd);
        assertEquals(1, rep.rolloversLinked);
        assertEquals(5_000_00, sweep.amount);
        assertEquals(100_00, odd.amount);
        // Tracking started the day before the first swept cycle (5 Nov).
        assertEquals(LocalDate.parse("2026-11-04"), c.rolloverFrom);
    }

    @Test
    public void occurrenceLinksOnlyWhenCertain() {
        RecurringRule r = new RecurringRule();
        r.id = 9;
        r.nextDue = LocalDate.parse("2026-12-05");
        Txn a = tx(1, TxType.EXPENSE, 499_00, "2026-10-05");
        a.recurringId = 9L;
        Txn b1 = tx(2, TxType.EXPENSE, 499_00, "2026-11-07");
        b1.recurringId = 9L;
        Txn b2 = tx(3, TxType.EXPENSE, 499_00, "2026-11-07");
        b2.recurringId = 9L;
        Txn late = tx(4, TxType.EXPENSE, 499_00, "2026-12-06"); // on/after next due: could be the next one
        late.recurringId = 9L;
        List<Txn> rows = new ArrayList<>(Arrays.asList(a, b1, b2, late));
        DataUpgrade.upgradeRows(rows, Collections.singletonList(r), Collections.emptyList(), new HashSet<>(),
                Collections.emptyList(), cfg(null), TODAY, new ArrayList<>());
        assertEquals(LocalDate.parse("2026-10-05"), a.occurrenceDate);
        assertNull(b1.occurrenceDate);
        assertNull(b2.occurrenceDate);
        assertNull(late.occurrenceDate);
    }

    @Test
    public void valuesBecomeDatedValuationsAndNegativesAreKeptForReview() {
        Holding steady = new Holding();
        steady.id = 1;
        steady.name = "Steady";
        steady.currentValue = 14_000_00L;
        steady.valueUpdated = LocalDate.parse("2026-11-01");
        Holding moved = new Holding();
        moved.id = 2;
        moved.name = "Moved";
        moved.currentValue = -2_000_00L;
        moved.valueUpdated = LocalDate.parse("2026-11-01");
        Txn redeem = tx(1, TxType.REDEEM, 10_000_00, "2026-11-20");
        redeem.holdingId = 2L;
        Txn oldBuy = tx(2, TxType.INVEST, 10_000_00, "2026-10-01");
        oldBuy.holdingId = 1L;
        List<Valuation> out = new ArrayList<>();
        DataUpgrade.Report rep = DataUpgrade.upgradeRows(new ArrayList<>(Arrays.asList(redeem, oldBuy)),
                Collections.emptyList(), Arrays.asList(steady, moved), new HashSet<>(), Collections.emptyList(),
                cfg(null), TODAY, out);

        assertEquals(2, out.size());
        Valuation v1 = out.get(0);
        assertEquals(1, v1.holdingId);
        assertEquals(LocalDate.parse("2026-11-01"), v1.date); // no flows after it: still that day's value
        assertFalse(v1.unknownDate);
        assertEquals(14_000_00, v1.value);

        Valuation v2 = out.get(1);
        assertEquals(2, v2.holdingId);
        assertTrue(v2.unknownDate);                            // flows after it: running value, date unknown
        assertEquals(TODAY, v2.date);
        assertEquals(-2_000_00, v2.value);                     // kept as recorded, never replaced by zero
        assertTrue(v2.needsReview());
        assertEquals(1, rep.review.size());
        assertEquals(Long.valueOf(-2_000_00L), moved.currentValue); // original kept for the record
    }
}
