package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out the automatic end-of-cycle moves (unspent Monthly money → Savings) for finished
 * cycles, and how they must change when history changes.
 *
 * <p>One routine serves both jobs:
 * <ul>
 *   <li><b>closing</b> newly finished cycles (after every unlock), and</li>
 *   <li><b>repairing</b> closed cycles after an older entry was added, edited or deleted, or the
 *       salary date moved a cycle boundary.</li>
 * </ul>
 * It recomputes the moves from the earliest affected cycle onwards, from the entries alone, and
 * returns the difference against the moves already stored. Applying the difference twice changes
 * nothing (idempotent). Manual transfers are never touched: only rows marked as rollovers
 * ({@code Txn.cycleEnd}) are compared.
 *
 * <p>Pure Java (no Android); covered by unit tests.
 */
public final class RolloverPlanner {
    private static final int MAX_CYCLES = 600;

    private RolloverPlanner() {}

    /** One change to the stored rollover moves. */
    public static final class Change {
        /** The stored row being updated or removed; null when a new move is added. */
        public final Txn existing;
        public final LocalDate cycleEnd;
        public final long accountId;
        public final long oldAmount;
        /** 0 when the move is removed. */
        public final long newAmount;
        /** For an added move: the entry to store. */
        public final Txn proposed;

        Change(Txn existing, LocalDate cycleEnd, long accountId, long oldAmount, long newAmount, Txn proposed) {
            this.existing = existing;
            this.cycleEnd = cycleEnd;
            this.accountId = accountId;
            this.oldAmount = oldAmount;
            this.newAmount = newAmount;
            this.proposed = proposed;
        }

        public boolean isAdd() {
            return existing == null;
        }

        public boolean isRemove() {
            return existing != null && newAmount == 0;
        }
    }

    public static final class Result {
        public final List<Change> changes;
        /** The new "closed through" date to store. */
        public final LocalDate closedThrough;

        Result(List<Change> changes, LocalDate closedThrough) {
            this.changes = changes;
            this.closedThrough = closedThrough;
        }

        public boolean isEmpty() {
            return changes.isEmpty();
        }
    }

    /**
     * @param all          every entry (including stored rollover moves); not modified
     * @param calc         cycle calculator built from {@code all}'s salary dates
     * @param fromDate     earliest day whose cycle must be (re)closed: the day after the last
     *                     closed cycle for a normal run, or the earliest changed day for a repair
     * @param lastClosed   current "closed through" date (non-null)
     * @param rolloverFrom cycles ending on or before this day are never touched (may be null)
     * @param today        cycles are closed only once over and final ({@link CycleCalculator#endIsFinal})
     * @param accountOrder accounts in the order leftovers are swept from
     * @param sweep        false in carry-forward mode: cycles are walked but no money moves
     */
    public static Result reconcile(List<Txn> all, CycleCalculator calc, LocalDate fromDate, LocalDate lastClosed,
                                   LocalDate rolloverFrom, LocalDate today, List<Long> accountOrder, boolean sweep) {
        LocalDate start = fromDate;
        if (rolloverFrom != null && !start.isAfter(rolloverFrom)) start = rolloverFrom.plusDays(1);
        Cycle from = calc.cycleFor(start);
        // Repair: also recompute the cycle before, because a moved salary date can shift that
        // closed cycle's end (and its move) to before the changed day.
        if (!start.isAfter(lastClosed)) from = calc.previous(from);
        int guard = 0;
        while (rolloverFrom != null && !from.start.isAfter(rolloverFrom) && guard++ < MAX_CYCLES) from = calc.next(from);

        List<Txn> base = new ArrayList<>(all.size());
        List<Txn> existing = new ArrayList<>();
        for (Txn t : all) {
            if (sweep && t.cycleEnd != null && !t.cycleEnd.isBefore(from.start)) existing.add(t);
            else base.add(t);
        }

        // Desired moves, cycle by cycle; each move is added to the working list so later cycles
        // start from the balance after it.
        Map<String, Txn> desired = new LinkedHashMap<>();
        LocalDate closed = null;
        Cycle c = from;
        guard = 0;
        while (c.end.isBefore(today) && calc.endIsFinal(c, today) && guard++ < MAX_CYCLES) {
            if (sweep) {
                Ledger atEnd = new Ledger(base, c.end);
                // Sweep only the net leftover: a credit card's negative Monthly balance (spent but
                // not yet paid) offsets the bank's positive one.
                long remaining = atEnd.fundTotal(Fund.MONTHLY);
                for (Long a : accountOrder) {
                    if (remaining <= 0) break;
                    long left = Math.min(atEnd.balance(a, Fund.MONTHLY), remaining);
                    if (left <= 0) continue;
                    remaining -= left;
                    Txn move = sweepTxn(c, a, left);
                    desired.put(c.end + ":" + a, move);
                    base.add(move);
                }
            }
            closed = c.end;
            c = calc.next(c);
        }

        List<Change> changes = new ArrayList<>();
        if (sweep) {
            Map<String, Txn> stored = new LinkedHashMap<>();
            for (Txn t : existing) {
                String k = t.cycleEnd + ":" + t.accountId;
                if (stored.containsKey(k)) {
                    changes.add(new Change(t, t.cycleEnd, t.accountId, t.amount, 0, null)); // duplicate move
                } else {
                    stored.put(k, t);
                }
            }
            for (Map.Entry<String, Txn> e : desired.entrySet()) {
                Txn want = e.getValue();
                Txn t = stored.remove(e.getKey());
                if (t == null) {
                    changes.add(new Change(null, want.cycleEnd, want.accountId, 0, want.amount, want));
                } else if (t.amount != want.amount || !t.date.equals(t.cycleEnd)) {
                    changes.add(new Change(t, t.cycleEnd, t.accountId, t.amount, want.amount, null));
                }
            }
            for (Txn t : stored.values()) changes.add(new Change(t, t.cycleEnd, t.accountId, t.amount, 0, null));
        }

        LocalDate through;
        if (closed != null) {
            through = closed;
        } else {
            LocalDate beforeFrom = from.start.minusDays(1);
            through = beforeFrom.isBefore(lastClosed) ? beforeFrom : lastClosed;
        }
        return new Result(changes, through);
    }

    /** The automatic move for one account at the end of a cycle (not yet stored). */
    public static Txn sweepTxn(Cycle c, long accountId, long amount) {
        Txn t = new Txn();
        t.type = TxType.TRANSFER;
        t.amount = amount;
        t.date = c.end;
        t.accountId = accountId;
        t.fund = Fund.MONTHLY;
        t.toAccountId = accountId;
        t.toFund = Fund.SAVINGS;
        t.note = "Unspent from cycle " + c.label() + " moved to savings";
        t.system = true;
        t.cycleEnd = c.end;
        return t;
    }
}
