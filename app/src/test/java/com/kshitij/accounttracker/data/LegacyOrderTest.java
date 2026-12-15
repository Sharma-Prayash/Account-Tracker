package com.kshitij.accounttracker.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.TxType;

import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** R18: before/after answers from schema-4 test builds become explicit positions, for review. */
public class LegacyOrderTest {
    private static Txn flow(long id, TxType type, int flags) {
        Txn t = new Txn();
        t.id = id;
        t.type = type;
        t.amount = 100_000;
        t.date = LocalDate.parse("2026-06-01");
        t.accountId = 1;
        t.fund = Fund.SAVINGS;
        t.holdingId = 90L;
        t.flags = flags;
        return t;
    }

    @Test
    public void answersBecomePositionsOnceAndAreMarkedForReview() {
        Txn after = flow(2, TxType.INVEST, Txn.FLAG_AFTER_SAME_DAY_VALUE);  // entered first, said "after"
        Txn plain = flow(3, TxType.INVEST, 0);                              // no answer, entered before
        Txn exit = flow(4, TxType.REDEEM, 0);                               // has a value entered with it
        List<Txn> txns = Arrays.asList(after, plain, exit);
        Valuation v = new Valuation();
        v.holdingId = 90;
        v.txnId = 4L;
        assertEquals(1, DataUpgrade.convertLegacyOrder(txns, Collections.singletonList(v)));
        assertEquals(1, plain.daySeq);
        assertEquals(2, exit.daySeq);
        assertEquals(3, after.daySeq);
        for (Txn t : txns) {
            assertEquals(0, t.flags & Txn.ORDER_FLAGS);
            assertTrue(t.has(Txn.FLAG_REVIEW_LEGACY));
        }
        // A second run changes nothing.
        assertEquals(0, DataUpgrade.convertLegacyOrder(txns, Collections.singletonList(v)));
        assertEquals(3, after.daySeq);
    }

    @Test
    public void daysWithoutOldAnswersAreLeftAlone() {
        Txn a = flow(2, TxType.INVEST, 0);
        Txn b = flow(3, TxType.REDEEM, 0);
        assertEquals(0, DataUpgrade.convertLegacyOrder(Arrays.asList(a, b), Collections.<Valuation>emptyList()));
        assertEquals(0, a.daySeq);
        assertEquals(0, a.flags);
    }
}
