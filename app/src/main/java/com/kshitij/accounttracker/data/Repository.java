package com.kshitij.accounttracker.data;

import android.content.Context;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.AuditEvent;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Ledger;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.RolloverPlanner;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.domain.TxnValidator;
import com.kshitij.accounttracker.domain.TxnValidator.Problem;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * All writes. Every write reads the current rows, validates with {@link TxnValidator} and writes
 * inside ONE database transaction, so a rejected or interrupted write leaves nothing behind, and
 * two writes can never both spend the same balance. Writes that touch a closed salary cycle also
 * repair its automatic end-of-cycle move in the same transaction.
 *
 * <p>Methods run on the background thread ({@code Bg}).
 */
public final class Repository {
    public static final String ROLLOVER_READ_ONLY = "This is the automatic end-of-cycle move to Savings. The app "
            + "recalculates it whenever an earlier entry changes, so it can't be edited or deleted by hand. To move "
            + "money back, add a transfer from Savings to Monthly.";
    private static final int AUDIT_KEEP = 1000;

    private final Context app;
    private final AppDatabase db;
    private final AppDao dao;

    private Repository(Context app, AppDatabase db) {
        this.app = app;
        this.db = db;
        this.dao = db.dao();
    }

    public static Repository of(Context c) {
        return new Repository(c.getApplicationContext(), AppDatabase.get(c));
    }

    AppDatabase db() {
        return db;
    }

    AppDao dao() {
        return dao;
    }

    Context context() {
        return app;
    }

    // ---------------------------------------------------------------- finance settings

    /** The financial settings row (created / upgraded on first use). */
    public FinanceConfig config() {
        return DataUpgrade.ensure(app, db);
    }

    private void putConfig(FinanceConfig c) {
        c.revision++;
        c.updatedAt = AppClock.nowMillis();
        dao.putConfig(c);
    }

    /**
     * Changes the salary-cycle settings. Any change restarts rollover tracking from the current
     * cycle: earlier cycles keep the moves they already have and are never recalculated.
     *
     * <p>R14: a waiting correction (see {@link FinanceConfig#pendingRepairFrom}) belongs to the OLD
     * settings, so it is applied first, under them, in this same transaction. If a closed account
     * still blocks it, nothing changes (settings, progress, marker and moves all stay) and the
     * {@link Problem} says which accounts to reopen. Replaying it under new settings could assign
     * entries to different cycles, so it is never deferred past the change.
     *
     * @throws Problem if a waiting correction can't be applied yet
     */
    public void setCycleSettings(int startDay, boolean salaryDriven, String rollover) {
        FinanceConfig saved = db.runInTransaction(() -> {
            FinanceConfig c = config();
            int day = Math.max(1, Math.min(28, startDay));
            String roll = FinanceConfig.ROLLOVER_CARRY.equals(rollover) ? FinanceConfig.ROLLOVER_CARRY : FinanceConfig.ROLLOVER_SAVINGS;
            boolean changed = c.cycleStartDay != day || c.salaryDriven != salaryDriven || !c.rollover.equals(roll);
            if (!changed) return c;
            if (c.pendingRepairFrom != null) {
                applyPendingRepair();
                c = config(); // re-read: the correction may have saved progress
                if (c.pendingRepairFrom != null) {
                    PendingRepair p = pendingRepair();
                    String who = p == null || p.blockingAccounts.isEmpty() ? "a closed account"
                            : String.join(", ", p.blockingAccounts);
                    throw new Problem(Problem.ENTRY, "A correction to the automatic move to Savings (from "
                            + c.pendingRepairFrom + ") is still waiting because it would change " + who + ", which "
                            + (p != null && p.blockingAccounts.size() > 1 ? "are" : "is") + " closed. It belongs to the "
                            + "current cycle settings, so they can't change yet. Reopen " + who + " (Accounts → Closed) to "
                            + "apply it, then change the settings. Nothing was changed.");
                }
            }
            c.cycleStartDay = day;
            c.salaryDriven = salaryDriven;
            c.rollover = roll;
            c.lastClosedEnd = null;
            c.rolloverFrom = null;
            c.pendingRepairFrom = null; // earlier cycles are never recalculated after a restart
            putConfig(c);
            audit("settings", "ok", "Cycle settings changed");
            return c;
        });
        Settings.of(app).mirror(saved);
    }

    public void setCurrency(String symbol) {
        FinanceConfig saved = db.runInTransaction(() -> {
            FinanceConfig c = config();
            c.currency = symbol;
            putConfig(c);
            return c;
        });
        Money.setSymbol(saved.currency);
        Settings.of(app).mirror(saved);
    }

    // ---------------------------------------------------------------- audit

    /** Records a sensitive action or automatic correction. Never pass secrets or file contents. */
    public void audit(String action, String outcome, String detail) {
        AuditEvent e = new AuditEvent();
        e.at = AppClock.nowMillis();
        e.action = action;
        e.outcome = outcome;
        e.detail = detail;
        long id = dao.insert(e);
        if (id % 50 == 0) dao.pruneAudit(AUDIT_KEEP);
    }

    public List<AuditEvent> auditLog(int limit) {
        return dao.audit(limit);
    }

    // ---------------------------------------------------------------- validation

    /** Validator lookups backed by the database (cached per write). */
    private final class DbRefs implements TxnValidator.Refs {
        private final Map<Long, Account> accounts = new HashMap<>();
        private final Map<Long, Person> persons = new HashMap<>();

        private Account acc(long id) {
            if (!accounts.containsKey(id)) accounts.put(id, dao.account(id));
            return accounts.get(id);
        }

        private Person per(long id) {
            if (!persons.containsKey(id)) persons.put(id, dao.person(id));
            return persons.get(id);
        }

        @Override
        public boolean accountExists(long id) {
            return acc(id) != null;
        }

        @Override
        public LocalDate accountClosedOn(long id) {
            Account a = acc(id);
            return a == null ? null : a.closedOn;
        }

        @Override
        public boolean personExists(long id) {
            return per(id) != null;
        }

        @Override
        public Long loanPerson(long loanId) {
            Loan l = dao.loan(loanId);
            return l == null ? null : l.personId;
        }

        @Override
        public boolean holdingExists(long id) {
            return dao.holding(id) != null;
        }

        @Override
        public String accountName(long id) {
            Account a = acc(id);
            return a == null ? "that account" : a.name;
        }

        @Override
        public String personName(long id) {
            Person p = per(id);
            return p == null ? "this person" : p.name;
        }
    }

    /** Runs every rule for replacing {@code before} by {@code after}. Must run inside the write's transaction. */
    private void validate(Txn before, Txn after) {
        DbRefs refs = new DbRefs();
        if (before != null) {
            // A closed account's balance must stay at zero: its entries are frozen until it's reopened.
            if (refs.accountClosedOn(before.accountId) != null) {
                throw new Problem(Problem.ACCOUNT, refs.accountName(before.accountId) + " is closed. Reopen it to change its entries.");
            }
            if (before.toAccountId != null && refs.accountClosedOn(before.toAccountId) != null) {
                throw new Problem(Problem.TO_ACCOUNT, refs.accountName(before.toAccountId) + " is closed. Reopen it to change its entries.");
            }
        }
        if (after != null) TxnValidator.checkShape(before, after, refs);
        Long p1 = before != null ? before.personId : null;
        Long p2 = after != null ? after.personId : null;
        if (p1 == null && p2 == null) return;
        List<Txn> rows = new ArrayList<>();
        if (p1 != null) rows.addAll(dao.txnsForPerson(p1));
        if (p2 != null && !p2.equals(p1)) rows.addAll(dao.txnsForPerson(p2));
        TxnValidator.checkHeld(rows, before, after, refs);
    }

    private long insertValidated(Txn t) {
        validate(null, t);
        if (t.createdAt == 0) t.createdAt = AppClock.nowMillis();
        t.id = dao.insert(t);
        return t.id;
    }

    // ---------------------------------------------------------------- closed-cycle repair

    private CycleCalculator calcFor(FinanceConfig cfg, List<Txn> rows) {
        return new CycleCalculator(cfg.cycleStartDay, cfg.salaryDriven,
                Snapshot.salaryDates(rows, Snapshot.salaryCategoryIds(dao.categories()), AppClock.today()));
    }

    private List<Long> accountOrder() {
        List<Long> out = new ArrayList<>();
        for (Account a : dao.accounts()) out.add(a.id);
        return out;
    }

    /**
     * Where a recalculation for a change dated {@code earliest} must start. A salary (received,
     * confirmed or removed) on that day can move the END of the cycle before it by up to
     * {@link CycleCalculator#WINDOW_DAYS}, so a change a few days after the last closed cycle can
     * still alter that cycle's move.
     */
    private static LocalDate repairStart(LocalDate earliest) {
        return earliest.minusDays(CycleCalculator.WINDOW_DAYS);
    }

    /** After a write dated {@code earliest}: if it can affect a closed cycle, recalculate the moves. */
    private List<RolloverPlanner.Change> repair(LocalDate earliest) {
        FinanceConfig cfg = config();
        LocalDate from = repairStart(earliest);
        if (cfg.lastClosedEnd == null || !cfg.sweeps() || from.isAfter(cfg.lastClosedEnd)) return Collections.emptyList();
        return reconcileAndApply(cfg, from, true);
    }

    /**
     * Recalculates end-of-cycle moves from {@code fromDate} and stores the result: moves are added,
     * updated in place or removed, and the "closed through" progress is saved in the same
     * transaction. Manual transfers are never touched.
     */
    List<RolloverPlanner.Change> reconcileAndApply(FinanceConfig cfg, LocalDate fromDate, boolean repairing) {
        List<Txn> rows = dao.txns();
        RolloverPlanner.Result r = RolloverPlanner.reconcile(rows, calcFor(cfg, rows), fromDate, cfg.lastClosedEnd,
                cfg.rolloverFrom, AppClock.today(), accountOrder(), cfg.sweeps());
        DbRefs refs = new DbRefs();
        rejectClosedAccountChanges(r.changes, refs); // before anything is written
        int changed = 0;
        for (RolloverPlanner.Change ch : r.changes) {
            if (!ch.isAdd()) changed++;
            if (ch.isAdd() && repairing) changed++;
            // Every new move is checked BEFORE the first write, so a refusal (which callers may
            // catch and continue after) can never leave half of the moves written.
            // History mode: an old cycle may end before an account was closed (it's open-checked above).
            if (ch.isAdd()) TxnValidator.checkShape(null, ch.proposed, refs, true);
        }
        for (RolloverPlanner.Change ch : r.changes) {
            if (ch.isAdd()) {
                Txn t = ch.proposed.copy();
                t.id = 0;
                t.createdAt = AppClock.nowMillis();
                t.id = dao.insert(t);
            } else if (ch.isRemove()) {
                dao.delete(ch.existing);
            } else {
                Txn t = ch.existing.copy();
                t.amount = ch.newAmount;
                t.date = ch.cycleEnd;
                dao.update(t);
            }
        }
        // Security log: content-free (no names, no amounts).
        if (changed > 0) audit("rollover_repair", "ok", changed + " automatic move(s) recalculated");
        boolean cfgChanged = false;
        // A blocked correction from an earlier run is done once a recalculation covering its day
        // succeeds (this one recalculated everything from fromDate on).
        if (cfg.pendingRepairFrom != null && !cfg.pendingRepairFrom.isBefore(fromDate)) {
            cfg.pendingRepairFrom = null;
            cfgChanged = true;
        }
        if (!r.closedThrough.equals(cfg.lastClosedEnd)) {
            cfg.lastClosedEnd = r.closedThrough;
            cfgChanged = true;
        }
        if (cfgChanged) putConfig(cfg);
        return r.changes;
    }

    /**
     * R8: a recalculation from {@code from} was refused (it would change a closed account). Saved
     * in the SAME transaction as the entries that made it necessary, so it can't be forgotten: every
     * later run starts from the earliest pending day until a recalculation covering it succeeds.
     */
    void notePendingRepair(FinanceConfig cfg, LocalDate from) {
        if (cfg.pendingRepairFrom != null && !from.isBefore(cfg.pendingRepairFrom)) return;
        cfg.pendingRepairFrom = from;
        putConfig(cfg);
    }

    /** What a waiting correction (R8) needs before it can be applied. */
    public static final class PendingRepair {
        /** The earliest day whose moves still need recalculating. */
        public LocalDate from;
        /** Closed accounts the correction would change: reopen them to let it through. */
        public final List<String> blockingAccounts = new ArrayList<>();
    }

    /** The waiting correction, or null if there is none. Writes nothing. */
    public PendingRepair pendingRepair() {
        return db.runInTransaction(() -> {
            FinanceConfig cfg = config();
            if (cfg.pendingRepairFrom == null) return null;
            PendingRepair p = new PendingRepair();
            p.from = cfg.pendingRepairFrom;
            if (cfg.lastClosedEnd == null || !cfg.sweeps()) return p;
            List<Txn> rows = dao.txns();
            List<RolloverPlanner.Change> changes = RolloverPlanner.reconcile(rows, calcFor(cfg, rows), p.from,
                    cfg.lastClosedEnd, cfg.rolloverFrom, AppClock.today(), accountOrder(), true).changes;
            DbRefs refs = new DbRefs();
            for (RolloverPlanner.Change ch : changes) {
                if (refs.accountClosedOn(ch.accountId) == null) continue;
                String name = refs.accountName(ch.accountId);
                if (!p.blockingAccounts.contains(name)) p.blockingAccounts.add(name);
            }
            return p;
        });
    }

    /**
     * Applies a waiting correction now if nothing blocks it any more (e.g. right after reopening the
     * account). Must run inside a transaction. @return the changes made (empty if none or still blocked)
     */
    private List<RolloverPlanner.Change> applyPendingRepair() {
        FinanceConfig cfg = config();
        if (cfg.pendingRepairFrom == null) return Collections.emptyList();
        if (cfg.lastClosedEnd == null || !cfg.sweeps()) {
            cfg.pendingRepairFrom = null;
            putConfig(cfg);
            return Collections.emptyList();
        }
        try {
            return reconcileAndApply(cfg, cfg.pendingRepairFrom, true);
        } catch (Problem stillBlocked) {
            // Another closed account is affected too: the marker stays (nothing was written).
            return Collections.emptyList();
        }
    }

    /**
     * A closed account's funds must all stay at zero. A recalculated end-of-cycle move on one would
     * break that (its total stays zero, but Monthly and Savings would not), so such a change is
     * refused, before anything is written. The account must be reopened, changed, and closed again
     * (closing settles every fund afresh).
     */
    private void rejectClosedAccountChanges(List<RolloverPlanner.Change> changes, DbRefs refs) {
        for (RolloverPlanner.Change ch : changes) {
            if (refs.accountClosedOn(ch.accountId) == null) continue;
            String name = refs.accountName(ch.accountId);
            throw new Problem(Problem.ENTRY, "This would change the automatic move to Savings for the cycle ending "
                    + ch.cycleEnd + " in " + name + ", which is closed. Reopen " + name + ", make this change, then close it "
                    + "again so its balance is settled afresh.");
        }
    }

    /** The changes a save/delete WOULD make to closed cycles (nothing is written). */
    private List<RolloverPlanner.Change> simulate(Txn before, Txn after) {
        FinanceConfig cfg = config();
        LocalDate earliest = repairStart(before == null ? after.date
                : after == null || before.date.isBefore(after.date) ? before.date : after.date);
        if (cfg.lastClosedEnd == null || !cfg.sweeps() || earliest.isAfter(cfg.lastClosedEnd)) return Collections.emptyList();
        List<Txn> rows = dao.txns();
        List<Txn> hyp = new ArrayList<>(rows.size() + 1);
        for (Txn t : rows) if (before == null || t.id != before.id) hyp.add(t);
        if (after != null) hyp.add(after);
        List<RolloverPlanner.Change> changes = RolloverPlanner.reconcile(hyp, calcFor(cfg, hyp), earliest, cfg.lastClosedEnd,
                cfg.rolloverFrom, AppClock.today(), accountOrder(), true).changes;
        rejectClosedAccountChanges(changes, new DbRefs());
        return changes;
    }

    // ---------------------------------------------------------------- transactions

    /** System fields the editor never changes are taken from the stored row. */
    private static void keepSystemFields(Txn before, Txn after) {
        after.cycleEnd = null;
        if (before == null) return;
        after.recurringId = before.recurringId;
        after.occurrenceDate = before.occurrenceDate;
        after.system = before.system;
        after.createdAt = before.createdAt;
    }

    /**
     * Validates the change and returns what it would do to closed cycles, without writing.
     *
     * @throws Problem if the entry would be rejected
     */
    public List<RolloverPlanner.Change> previewSave(Txn t) {
        return db.runInTransaction(() -> {
            Txn before = t.id != 0 ? dao.txn(t.id) : null;
            if (t.id != 0 && before == null) throw new Problem(Problem.ENTRY, "This entry no longer exists.");
            if (before != null && before.isRollover()) throw new Problem(Problem.ENTRY, ROLLOVER_READ_ONLY);
            Txn after = t.copy();
            keepSystemFields(before, after);
            validate(before, after);
            return simulate(before, after);
        });
    }

    /** @throws Problem if deleting would be rejected */
    public List<RolloverPlanner.Change> previewDelete(long id) {
        return db.runInTransaction(() -> {
            Txn before = dao.txn(id);
            if (before == null) return Collections.<RolloverPlanner.Change>emptyList();
            if (before.isRollover()) throw new Problem(Problem.ENTRY, ROLLOVER_READ_ONLY);
            validate(before, null);
            return simulate(before, null);
        });
    }

    /**
     * Validates and saves an entry, then repairs any closed cycle it affects, all in one
     * transaction. Saving also counts as reviewing it (clears "unverified" / "review" marks).
     *
     * @return the changes made to automatic end-of-cycle moves
     * @throws Problem if the entry is rejected (nothing is written)
     */
    public List<RolloverPlanner.Change> saveTxn(Txn t) {
        return saveTxn(t, null);
    }

    /**
     * R10: what is left of an investment after a withdrawal, entered with it. Stored as that day's
     * value (linked to the withdrawal), so the value never has to be guessed by subtracting the
     * withdrawal from an older value: a profitable withdrawal can't turn into a negative value.
     */
    public static final class AfterWithdrawal {
        /** What's left right after the withdrawal; null = you don't know it (R15). */
        public final Long remaining;

        private AfterWithdrawal(Long remaining) {
            this.remaining = remaining;
        }

        /** Everything was withdrawn: nothing remains. */
        public static AfterWithdrawal all() {
            return new AfterWithdrawal(0L);
        }

        /** Part was withdrawn; {@code remainingValue} is what's left, or null if unknown. */
        public static AfterWithdrawal partial(Long remainingValue) {
            return new AfterWithdrawal(remainingValue);
        }
    }

    /**
     * R17: where an investment entry goes among the same investment's OTHER entries that day,
     * as the screen showed them ({@link Txn#DAY_ORDER}).
     */
    public static final class Placement {
        /** The other entries' ids, in the order shown; checked again when saving (stale = refused). */
        final List<Long> others;
        /** 0 = before all of them, {@code others.size()} = after all of them. */
        final int position;

        public Placement(List<Long> othersInOrder, int position) {
            this.others = new ArrayList<>(othersInOrder);
            this.position = position;
        }
    }

    public List<RolloverPlanner.Change> saveTxn(Txn t, AfterWithdrawal after) {
        return saveTxn(t, after, null);
    }

    /**
     * @param after for a withdrawal from an investment: what's left after it (replaces any value
     *              entered with it before); null keeps the value already entered with it, which
     *              then follows the entry's date.
     * @param place for an investment entry: its position among that day's other entries; null =
     *              keep its position (an unchanged day), or last (new, or moved to another day)
     */
    public List<RolloverPlanner.Change> saveTxn(Txn t, AfterWithdrawal after, Placement place) {
        if (after != null && after.remaining != null) {
            if (after.remaining < 0) throw new Problem(Problem.AMOUNT, "What's left can't be negative");
            if (after.remaining > TxnValidator.MAX_ABS_AMOUNT) throw new Problem(Problem.AMOUNT, "Amount is too large");
        }
        long originalId = t.id;
        try {
            return db.runInTransaction(() -> {
                Txn before = t.id != 0 ? dao.txn(t.id) : null;
                if (t.id != 0 && before == null) throw new Problem(Problem.ENTRY, "This entry no longer exists.");
                if (before != null && before.isRollover()) throw new Problem(Problem.ENTRY, ROLLOVER_READ_ONLY);
                keepSystemFields(before, t);
                t.flags &= ~(Txn.FLAG_UNVERIFIED | Txn.REVIEW_FLAGS | Txn.ORDER_FLAGS);
                validate(before, t);
                // R17/R18: only this entry moves; every other pair keeps its order. Same transaction.
                List<Txn> renumbered = placeInDay(before, t, place);
                if (before == null) {
                    t.createdAt = AppClock.nowMillis();
                    // Keep the new id: a repeated save then updates instead of inserting a duplicate.
                    t.id = dao.insert(t);
                } else {
                    dao.update(t);
                }
                for (Txn o : renumbered) dao.update(o); // position only: no amount, date or balance change
                syncValueAfterWithdrawal(t, after);
                LocalDate earliest = before == null || t.date.isBefore(before.date) ? t.date : before.date;
                return repair(earliest);
            });
        } catch (RuntimeException e) {
            t.id = originalId; // rolled back: a retry must insert again
            throw e;
        }
    }

    /** @throws Problem if deleting would break a rule (nothing is deleted) */
    public List<RolloverPlanner.Change> deleteTxn(long id) {
        return db.runInTransaction(() -> {
            Txn before = dao.txn(id);
            if (before == null) return Collections.<RolloverPlanner.Change>emptyList();
            if (before.isRollover()) throw new Problem(Problem.ENTRY, ROLLOVER_READ_ONLY);
            validate(before, null);
            // Undo: a value entered with this withdrawal goes with it; earlier values stay.
            for (Valuation v : dao.valuationsForTxn(id)) dao.delete(v);
            dao.delete(before);
            return repair(before.date);
        });
    }

    /**
     * Gives an investment entry its position within its day (R17/R18) and renumbers that day's
     * entries 1…n in the resulting order: the others keep their relative order (no surviving pair
     * is ever reversed), only {@code t} is inserted or moved. In-transaction; writes nothing itself.
     *
     * @return the other entries whose position number changed (to be updated with {@code t})
     * @throws Problem if {@code place} was chosen from a list that has changed since
     */
    private List<Txn> placeInDay(Txn before, Txn t, Placement place) {
        if (!t.isInvestmentFlow()) {
            t.daySeq = 0;
            return Collections.emptyList();
        }
        boolean sameDay = before != null && before.isInvestmentFlow()
                && before.holdingId.equals(t.holdingId) && before.date.equals(t.date);
        List<Txn> others = new ArrayList<>();
        for (Txn o : dao.holdingFlowsOn(t.holdingId, t.date)) if (o.id != t.id) others.add(o);
        others.sort(Txn.DAY_ORDER);
        int pos;
        if (place != null) {
            List<Long> ids = new ArrayList<>();
            for (Txn o : others) ids.add(o.id);
            if (!ids.equals(place.others) || place.position < 0 || place.position > others.size()) {
                throw new Problem(Problem.ORDER, "This investment's other entries on that day changed since you chose the "
                        + "order. Nothing was saved. Choose the order again.");
            }
            pos = place.position;
        } else if (sameDay) {
            // Unchanged day: keep its place.
            Txn self = before.copy();
            pos = 0;
            for (Txn o : others) if (Txn.DAY_ORDER.compare(o, self) < 0) pos++;
        } else {
            pos = others.size(); // new, or moved here: last (the editor asks when it matters)
        }
        List<Txn> ordered = new ArrayList<>(others);
        ordered.add(pos, t);
        List<Txn> changed = new ArrayList<>();
        long seq = 1;
        for (Txn x : ordered) {
            long s = seq++;
            if (x == t) {
                t.daySeq = s;
            } else if (x.daySeq != s) {
                x.daySeq = s;
                changed.add(x);
            }
        }
        return changed;
    }

    /** Keeps the value entered with a withdrawal (R10) in step with the entry. In-transaction. */
    private void syncValueAfterWithdrawal(Txn t, AfterWithdrawal after) {
        List<Valuation> linked = dao.valuationsForTxn(t.id);
        boolean withdrawal = t.type == TxType.REDEEM && t.holdingId != null;
        if (!withdrawal || after != null) {
            for (Valuation v : linked) dao.delete(v);
        } else {
            // Kept: it follows the entry's date and investment.
            for (Valuation v : linked) {
                if (v.holdingId != t.holdingId) {
                    dao.delete(v);
                } else if (!v.date.equals(t.date)) {
                    v.date = t.date;
                    dao.update(v);
                }
            }
        }
        if (!withdrawal || after == null) return;
        Valuation v = new Valuation();
        v.holdingId = t.holdingId;
        v.date = t.date; // a snapshot right after this withdrawal (see HoldingValue)
        v.txnId = t.id;
        if (after.remaining == null) {
            // R15: "only part, and I don't know what's left" is kept as such, so it is never
            // mistaken for a full exit (or a legacy entry with no answer).
            v.value = 0;
            v.flags = Valuation.FLAG_VALUE_UNKNOWN;
            v.note = "Value unknown after a partial withdrawal";
        } else {
            v.value = after.remaining;
            v.note = after.remaining == 0 ? "Fully withdrawn" : "Left after a withdrawal";
        }
        v.createdAt = AppClock.nowMillis();
        dao.insert(v);
    }

    /** "Yes, that happened": clears the unverified / review marks. */
    public void confirmTxn(long id) {
        db.runInTransaction(() -> {
            Txn t = dao.txn(id);
            if (t == null) return;
            boolean wasUnverified = t.has(Txn.FLAG_UNVERIFIED);
            t.flags &= ~(Txn.FLAG_UNVERIFIED | Txn.REVIEW_FLAGS);
            dao.update(t);
            // A confirmed salary now counts as received, which can move where a cycle starts.
            if (wasUnverified && isSalary(t)) repair(t.date);
        });
    }

    public void confirmAllUnverified() {
        db.runInTransaction(() -> {
            LocalDate earliestSalary = null;
            for (Txn t : dao.unverifiedTxns()) {
                t.flags &= ~Txn.FLAG_UNVERIFIED;
                dao.update(t);
                if (isSalary(t) && (earliestSalary == null || t.date.isBefore(earliestSalary))) earliestSalary = t.date;
            }
            if (earliestSalary != null) repair(earliestSalary);
        });
    }

    private boolean isSalary(Txn t) {
        return t.type == TxType.INCOME && t.categoryId != null
                && Snapshot.salaryCategoryIds(dao.categories()).contains(t.categoryId);
    }

    /**
     * "It didn't happen" for an automatically posted instalment (e.g. the debit failed): the entry
     * is removed so it changes no balance; the schedule stays on its next date.
     */
    public MarkResult removeUnverified(long id) {
        return db.runInTransaction(() -> {
            Txn t = dao.txn(id);
            if (t == null) return MarkResult.MISSING;
            // Confirmed (or edited) since the screen was shown: that newer answer stands.
            if (!t.has(Txn.FLAG_UNVERIFIED)) return MarkResult.STALE;
            deleteTxn(id);
            audit("schedule", "not_happened", "An automatic entry was removed");
            return MarkResult.RECORDED;
        });
    }

    /** The outcome of a schedule action, so the screen only reports success for a real write. */
    public enum MarkResult {
        /** Written now. */
        RECORDED,
        /** That instalment was already recorded: nothing new was written. */
        ALREADY_RECORDED,
        /** The schedule has moved on since the screen was shown: nothing was written. */
        STALE,
        /**
         * Same due date, but the schedule was edited since the screen was shown (amount, account,
         * kind…): nothing was written. Show the current details and ask again.
         */
        CHANGED,
        /** The schedule or entry no longer exists, or has ended: nothing was written. */
        MISSING
    }

    // ---------------------------------------------------------------- accounts

    private static void checkAccountText(Account a) {
        TxnValidator.checkLength(a.name, TxnValidator.MAX_NAME, "The name");
        TxnValidator.checkLength(a.emoji, TxnValidator.MAX_EMOJI, "The icon");
        TxnValidator.checkLength(a.note, TxnValidator.MAX_NOTE, "The note");
    }

    private static void checkLoanText(Loan l) {
        TxnValidator.checkLength(l.title, TxnValidator.MAX_NAME, "The title");
        TxnValidator.checkLength(l.note, TxnValidator.MAX_NOTE, "The note");
    }

    /** Creates an account with opening balances per fund (as system adjustments dated today). */
    public long createAccount(Account a, long monthly, long savings, long invest) {
        checkAccountText(a);
        return db.runInTransaction(() -> {
            a.createdAt = AppClock.nowMillis();
            a.closedOn = null;
            a.id = dao.insert(a);
            opening(a.id, Fund.MONTHLY, monthly);
            opening(a.id, Fund.SAVINGS, savings);
            opening(a.id, Fund.INVEST, invest);
            return a.id;
        });
    }

    private void opening(long accountId, Fund fund, long amount) {
        if (amount == 0) return;
        Txn t = new Txn();
        t.type = TxType.ADJUST;
        t.amount = amount;
        t.accountId = accountId;
        t.fund = fund;
        t.date = AppClock.today();
        t.note = "Opening balance";
        t.system = true;
        insertValidated(t);
    }

    /** Saves name, icon, colour, archived. The closed state only changes through close/reopen. */
    public void updateAccount(Account a) {
        checkAccountText(a);
        db.runInTransaction(() -> {
            Account stored = dao.account(a.id);
            if (stored == null) throw new Problem(Problem.ACCOUNT, "This account no longer exists.");
            a.closedOn = stored.closedOn;
            dao.update(a);
        });
    }

    /**
     * Sets a fund's balance TODAY to {@code target} by posting the difference as an adjustment.
     * Only entries dated today or earlier count: a planned entry never turns into a correction.
     */
    public void setFundBalance(long accountId, Fund fund, long target, String note) {
        db.runInTransaction(() -> {
            LocalDate today = AppClock.today();
            long current = new Ledger(dao.txnsForAccount(accountId), today).balance(accountId, fund);
            long delta = target - current;
            if (delta == 0) return;
            Txn t = new Txn();
            t.type = TxType.ADJUST;
            t.amount = delta;
            t.accountId = accountId;
            t.fund = fund;
            t.date = today;
            t.note = note == null ? "Balance correction" : note;
            insertValidated(t);
            repair(today);
        });
    }

    public enum DeleteResult { DELETED, HAS_ENTRIES, HAS_SCHEDULES, MISSING }

    /**
     * Permanently deletes an account only if nothing refers to it: no entries (including transfers
     * to or from it) and no schedules. Deleting a used account would silently change other
     * accounts' balances, so those must be closed instead.
     */
    public DeleteResult deleteAccount(long accountId) {
        return db.runInTransaction(() -> {
            if (dao.account(accountId) == null) return DeleteResult.MISSING;
            if (dao.txnCountForAccount(accountId) > 0) return DeleteResult.HAS_ENTRIES;
            if (dao.ruleCountForAccount(accountId) > 0) return DeleteResult.HAS_SCHEDULES;
            dao.unlinkHoldings(accountId);
            dao.deleteAccount(accountId);
            return DeleteResult.DELETED;
        });
    }

    public int txnCountForAccount(long id) {
        return dao.txnCountForAccount(id);
    }

    /** What closing an account involves. */
    public static final class ClosurePlan {
        public Account account;
        /** Today's balance of Monthly, Savings, Invest reserve. */
        public final long[] funds = new long[3];
        /** Others' money in the account, per person (non-zero only). */
        public final Map<Long, Long> heldByPerson = new LinkedHashMap<>();
        public final Map<Long, String> personNames = new HashMap<>();
        /** Others'-money balance not explained by person entries (should be 0). */
        public long heldUnattributed;
        /** Active schedules paying from or into it: they end on closing. */
        public final List<RecurringRule> rules = new ArrayList<>();
        /** Entries on it dated after today. */
        public int planned;

        public boolean needsSettlement() {
            for (long v : funds) if (v != 0) return true;
            for (long v : heldByPerson.values()) if (v != 0) return true;
            return false;
        }
    }

    public ClosurePlan closurePlan(long accountId) {
        return db.runInTransaction(() -> {
            ClosurePlan p = new ClosurePlan();
            p.account = dao.account(accountId);
            if (p.account == null) return p;
            LocalDate today = AppClock.today();
            List<Txn> rows = dao.txnsForAccount(accountId);
            Ledger now = new Ledger(rows, today);
            p.funds[0] = now.balance(accountId, Fund.MONTHLY);
            p.funds[1] = now.balance(accountId, Fund.SAVINGS);
            p.funds[2] = now.balance(accountId, Fund.INVEST);
            long attributed = 0;
            for (Txn t : rows) {
                if (t.date.isAfter(today)) {
                    p.planned++;
                    continue;
                }
                long e = TxnValidator.heldEffect(t);
                if (e == 0 || t.personId == null || t.accountId != accountId) continue;
                Long cur = p.heldByPerson.get(t.personId);
                p.heldByPerson.put(t.personId, (cur == null ? 0 : cur) + e);
                attributed += e;
            }
            p.heldByPerson.values().removeIf(v -> v == 0);
            for (Long pid : p.heldByPerson.keySet()) {
                Person per = dao.person(pid);
                p.personNames.put(pid, per == null ? "Deleted person" : per.name);
            }
            p.heldUnattributed = now.balance(accountId, Fund.HELD) - attributed;
            p.rules.addAll(dao.activeRulesForAccount(accountId));
            return p;
        });
    }

    /**
     * Closes an account: its balance (each fund, and each person's money it holds) moves to
     * {@code destId} with ordinary, searchable entries dated today; schedules using it end today;
     * then it is marked closed. All or nothing. Other accounts' history is untouched.
     */
    public void closeAccount(long accountId, Long destId) {
        db.runInTransaction(() -> {
            // Every finished cycle must be closed BEFORE the balance is settled: a move to Savings
            // dated before the closure but added after it would leave the closed account's
            // Monthly and Savings non-zero (even though its total stays zero).
            FinanceConfig cfg = config();
            if (cfg.sweeps() && cfg.lastClosedEnd != null) {
                // A waiting correction (R8) is applied first too, so the balances settled below are final.
                LocalDate from = cfg.lastClosedEnd.plusDays(1);
                boolean pending = cfg.pendingRepairFrom != null && cfg.pendingRepairFrom.isBefore(from);
                try {
                    reconcileAndApply(cfg, pending ? cfg.pendingRepairFrom : from, pending);
                } catch (Problem blocked) {
                    if (!pending) throw blocked;
                    // The waiting correction is blocked by another closed account (nothing was
                    // written). It stays waiting; the finished cycles are still closed normally.
                    reconcileAndApply(cfg, from, false);
                }
                LocalDate currentStart = calcFor(cfg, dao.txns()).cycleFor(AppClock.today()).start;
                if (cfg.lastClosedEnd.isBefore(currentStart.minusDays(1))) {
                    throw new Problem(Problem.ENTRY, "The last salary cycle isn't closed yet: the app waits up to 6 days "
                            + "after the usual salary day for a late salary before moving its leftover to Savings. Record the "
                            + "salary, or try again in a few days, then close this account.");
                }
            }
            ClosurePlan p = closurePlan(accountId);
            if (p.account == null) throw new Problem(Problem.ACCOUNT, "This account no longer exists.");
            if (p.account.isClosed()) return;
            if (p.planned > 0) {
                throw new Problem(Problem.ENTRY, p.planned + (p.planned == 1 ? " entry" : " entries")
                        + " on this account " + (p.planned == 1 ? "is" : "are") + " dated after today. Move or delete them first.");
            }
            if (p.heldUnattributed != 0) {
                throw new Problem(Problem.ENTRY, "Part of the others'-money balance here isn't linked to a person. Correct it first.");
            }
            LocalDate today = AppClock.today();
            String name = p.account.name;
            if (p.needsSettlement()) {
                if (destId == null || destId == accountId) {
                    throw new Problem(Problem.TO_ACCOUNT, "Pick the account that receives the balance.");
                }
                Account dest = dao.account(destId);
                if (dest == null || dest.isClosed()) throw new Problem(Problem.TO_ACCOUNT, "Pick an open account to receive the balance.");
                String note = "Balance moved when " + name + " was closed";
                Fund[] funds = {Fund.MONTHLY, Fund.SAVINGS, Fund.INVEST};
                for (int i = 0; i < funds.length; i++) {
                    long b = p.funds[i];
                    if (b == 0) continue;
                    Txn t = new Txn();
                    t.type = TxType.TRANSFER;
                    t.date = today;
                    t.note = note;
                    t.fund = funds[i];
                    t.toFund = funds[i];
                    if (b > 0) {
                        t.accountId = accountId;
                        t.toAccountId = destId;
                        t.amount = b;
                    } else {
                        // e.g. a card that's owed: paid off from the receiving account.
                        t.accountId = destId;
                        t.toAccountId = accountId;
                        t.amount = -b;
                    }
                    insertValidated(t);
                }
                for (Map.Entry<Long, Long> e : p.heldByPerson.entrySet()) {
                    long amt = e.getValue();
                    if (amt < 0) {
                        throw new Problem(Problem.ENTRY, p.personNames.get(e.getKey())
                                + "'s money here is below zero. Correct their entries first.");
                    }
                    Txn out = new Txn();
                    out.type = TxType.HOLD_OUT;
                    out.amount = amt;
                    out.date = today;
                    out.accountId = accountId;
                    out.fund = Fund.HELD;
                    out.personId = e.getKey();
                    out.note = note;
                    insertValidated(out);
                    Txn in = out.copy();
                    in.id = 0;
                    in.createdAt = 0;
                    in.type = TxType.HOLD_IN;
                    in.accountId = destId;
                    insertValidated(in);
                }
            }
            // Every fund AND every person's money in it must be exactly zero.
            List<Txn> settled = dao.txnsForAccount(accountId);
            Ledger after = new Ledger(settled, today);
            for (Fund f : Fund.values()) {
                if (after.balance(accountId, f) != 0) {
                    throw new IllegalStateException("The balance didn't settle to zero; nothing was changed.");
                }
            }
            for (Map.Entry<String, Long> e : TxnValidator.heldByPair(settled).entrySet()) {
                if (e.getKey().endsWith(":" + accountId) && e.getValue() != 0) {
                    throw new IllegalStateException("Someone's money here didn't settle to zero; nothing was changed.");
                }
            }
            for (RecurringRule r : p.rules) {
                r.endDate = today;
                r.active = false;
                r.promptedFor = null;
                r.revision++;
                dao.update(r);
            }
            Account a = p.account;
            a.closedOn = today;
            dao.update(a);
            audit("account_close", "ok", "An account was closed" + (p.rules.isEmpty() ? "" : ", " + p.rules.size() + " schedule(s) ended"));
        });
    }

    /**
     * Reopens an account. A correction that was waiting because this account was closed (R8) is
     * applied in the same transaction.
     *
     * @return the automatic moves that were corrected (empty if none)
     */
    public List<RolloverPlanner.Change> reopenAccount(long accountId) {
        return db.runInTransaction(() -> {
            Account a = dao.account(accountId);
            if (a == null || !a.isClosed()) return Collections.<RolloverPlanner.Change>emptyList();
            a.closedOn = null;
            dao.update(a);
            audit("account_reopen", "ok", "An account was reopened");
            return applyPendingRepair();
        });
    }

    // ---------------------------------------------------------------- categories

    public long saveCategory(Category c) {
        TxnValidator.checkLength(c.name, TxnValidator.MAX_NAME, "The name");
        TxnValidator.checkLength(c.emoji, TxnValidator.MAX_EMOJI, "The icon");
        if (c.id == 0) return dao.insert(c);
        dao.update(c);
        return c.id;
    }

    /** Deletes when unused, otherwise archives (history keeps its category). Returns true if deleted. */
    public boolean deleteOrArchiveCategory(Category c, Snapshot s) {
        boolean used = dao.txnCountForCategory(c.id) > 0 || !s.childrenOf(c.id).isEmpty();
        if (!used) {
            for (RecurringRule r : s.rules) if (r.categoryId != null && r.categoryId == c.id) used = true;
        }
        if (used) {
            c.archived = true;
            dao.update(c);
            return false;
        }
        dao.delete(c);
        return true;
    }

    // ---------------------------------------------------------------- budgets

    public void saveBudget(Budget b) {
        TxnValidator.checkLength(b.name, TxnValidator.MAX_NAME, "The name");
        TxnValidator.checkLength(b.emoji, TxnValidator.MAX_EMOJI, "The icon");
        if (b.id == 0) {
            b.createdAt = AppClock.nowMillis();
            b.id = dao.insert(b);
        } else {
            dao.update(b);
        }
    }

    public void deleteBudget(Budget b) {
        dao.delete(b);
    }

    // ---------------------------------------------------------------- holdings & valuations

    /**
     * Saves an investment and, if {@code newValue} is given, records it as a valuation dated
     * {@code valueDate}. Money flows are never touched, and flows never touch valuations.
     */
    public long saveHolding(Holding h, Long newValue, LocalDate valueDate) {
        TxnValidator.checkLength(h.name, TxnValidator.MAX_NAME, "The name");
        TxnValidator.checkLength(h.institution, TxnValidator.MAX_NAME, "The bank / AMC name");
        TxnValidator.checkLength(h.note, TxnValidator.MAX_NOTE, "The note");
        long originalId = h.id;
        try {
            return db.runInTransaction(() -> {
                // Store the new id so a repeated save updates instead of inserting a duplicate.
                if (h.id == 0) h.id = dao.insert(h);
                else dao.update(h);
                if (newValue != null) addValuationInTxn(h.id, valueDate == null ? AppClock.today() : valueDate, newValue, null);
                return h.id;
            });
        } catch (RuntimeException e) {
            h.id = originalId;
            throw e;
        }
    }

    public void addValuation(long holdingId, LocalDate date, long value, String note) {
        db.runInTransaction(() -> addValuationInTxn(holdingId, date, value, note));
    }

    private void addValuationInTxn(long holdingId, LocalDate date, long value, String note) {
        if (dao.holding(holdingId) == null) throw new Problem(Problem.HOLDING, "This investment no longer exists.");
        if (value < 0) throw new Problem(Problem.AMOUNT, "A value can't be negative");
        if (value > TxnValidator.MAX_ABS_AMOUNT) throw new Problem(Problem.AMOUNT, "Amount is too large");
        if (date == null || date.isAfter(AppClock.today())) throw new Problem(Problem.DATE, "A value can't be dated in the future");
        Valuation v = new Valuation();
        v.holdingId = holdingId;
        v.date = date;
        v.value = value;
        v.note = note;
        v.createdAt = AppClock.nowMillis();
        dao.insert(v);
    }

    public void deleteValuation(long id) {
        db.runInTransaction(() -> {
            Valuation v = dao.valuation(id);
            if (v != null) dao.delete(v);
        });
    }

    /** "Stop tracking the value": removes its valuations; it is then shown at cost (or interest estimate). */
    public void clearValuations(long holdingId) {
        dao.deleteValuationsFor(holdingId);
    }

    /** Only holdings with no history can be deleted; others should be closed. */
    public boolean deleteHolding(Holding h) {
        return db.runInTransaction(() -> {
            if (dao.txnCountForHolding(h.id) > 0) return false;
            for (RecurringRule r : dao.rules()) {
                if (r.holdingId != null && r.holdingId == h.id) dao.delete(r);
            }
            dao.deleteValuationsFor(h.id);
            dao.delete(h);
            return true;
        });
    }

    // ---------------------------------------------------------------- scheduled payments

    /**
     * @param recomputeNextDue true to set {@code nextDue} to the first due date on/after the start
     *                         date; false keeps the caller's {@code nextDue}.
     */
    public void saveRule(RecurringRule r, boolean recomputeNextDue) {
        checkRuleText(r);
        RecurringRule w = r.copy(); // r is only updated after the commit
        db.runInTransaction(() -> saveRuleInTxn(w, recomputeNextDue));
        takeSaved(w, r);
    }

    /**
     * R11: creates a schedule AND records its past instalments (each on its own due date) in ONE
     * transaction. If any instalment or the cycle recalculation fails, nothing is kept: no
     * schedule, no entries. {@code r} is updated only after the commit, so a retry starts clean.
     *
     * @param pastCount how many past instalments the user chose to record; "payments left" was
     *                  entered as counted from the next one, so these come on top of it
     */
    public void createRuleWithPast(RecurringRule r, int pastCount, LocalDate today) {
        checkRuleText(r);
        if (r.id != 0) throw new Problem(Problem.ENTRY, "This schedule is already saved.");
        RecurringRule w = r.copy();
        db.runInTransaction(() -> {
            if (w.remaining != null) w.remaining = w.remaining + pastCount;
            saveRuleInTxn(w, true);
            // Exactly the instalments the question listed (never more, even if the date changed).
            recordDueInTxn(w, today, pastCount);
        });
        takeSaved(w, r);
    }

    private static void checkRuleText(RecurringRule r) {
        TxnValidator.checkLength(r.name, TxnValidator.MAX_NAME, "The name");
        TxnValidator.checkLength(r.note, TxnValidator.MAX_NOTE, "The note");
    }

    /** Copies what saving changed back to the caller's object (only after a commit). */
    private static void takeSaved(RecurringRule saved, RecurringRule r) {
        r.id = saved.id;
        r.nextDue = saved.nextDue;
        r.remaining = saved.remaining;
        r.active = saved.active;
        r.revision = saved.revision;
    }

    /** In-transaction. Refuses to overwrite a schedule that changed since {@code r} was read (R12). */
    private void saveRuleInTxn(RecurringRule r, boolean recomputeNextDue) {
        if (recomputeNextDue) r.nextDue = Recurrence.firstDue(r.startDate, r.freq, r.anchorDay);
        r.active = !Recurrence.isExhausted(r) && r.active;
        if (r.id == 0) {
            r.revision = 0;
            r.id = dao.insert(r);
            return;
        }
        RecurringRule stored = dao.rule(r.id);
        if (stored == null) throw new Problem(Problem.ENTRY, "This schedule no longer exists.");
        if (stored.revision != r.revision) {
            throw new Problem(Problem.ENTRY, "This schedule changed after you opened it (an instalment was recorded "
                    + "or skipped, or it was edited). Nothing was saved. Close this screen and open the schedule again.");
        }
        r.revision = stored.revision + 1;
        dao.update(r);
    }

    /**
     * Deletes the schedule the screen showed. Refused if it changed since (R12): an instalment was
     * recorded or it was edited elsewhere.
     */
    public void deleteRule(RecurringRule r) {
        db.runInTransaction(() -> {
            RecurringRule stored = dao.rule(r.id);
            if (stored == null) return;
            if (stored.revision != r.revision) {
                throw new Problem(Problem.ENTRY, "This schedule changed after you opened it. Nothing was deleted. "
                        + "Close this screen and open the schedule again.");
            }
            dao.delete(stored);
        });
    }

    void advance(RecurringRule r) {
        r.nextDue = Recurrence.next(r.nextDue, r.freq, r.anchorDay);
        if (r.remaining != null) r.remaining = r.remaining - 1;
        if (Recurrence.isExhausted(r)) r.active = false;
        r.revision++; // progress changed: older confirmation screens are now stale
    }

    /**
     * Posts one occurrence of a schedule: {@code occurrence} is the due date it settles, {@code date}
     * when it actually happened. Validated like any entry. Must run inside a transaction.
     *
     * @return the stored entry, or null if that occurrence was already recorded (never twice)
     */
    Txn post(RecurringRule r, LocalDate occurrence, LocalDate date, long amount, int flags) {
        Txn t = new Txn();
        t.type = r.kind;
        t.amount = amount;
        t.date = date;
        t.accountId = r.accountId;
        t.fund = r.fund;
        t.recurringId = r.id;
        t.occurrenceDate = occurrence;
        t.flags = flags;
        t.note = r.name;
        t.createdAt = AppClock.nowMillis();
        switch (r.kind) {
            case EXPENSE:
            case INCOME:
                t.categoryId = r.categoryId;
                break;
            case INVEST:
                t.holdingId = r.holdingId;
                break;
            case TRANSFER:
                t.toAccountId = r.toAccountId;
                t.toFund = r.toFund;
                break;
            default:
                break;
        }
        validate(null, t);
        if (t.isInvestmentFlow()) {
            // Last among that investment's entries that day (R17).
            long max = 0;
            for (Txn o : dao.holdingFlowsOn(t.holdingId, t.date)) max = Math.max(max, o.daySeq);
            t.daySeq = max + 1;
        }
        long id = dao.insertIgnore(t);
        if (id == -1) return null;
        t.id = id;
        return t;
    }

    /**
     * Checks, inside the write's transaction, that the schedule is still on the instalment the
     * screen showed ({@code expectedDue}). Returns null if it is, otherwise why nothing may be written.
     */
    private MarkResult checkExpected(RecurringRule r, LocalDate expectedDue, long expectedRevision) {
        if (r == null || !r.active) return MarkResult.MISSING;
        if (!r.nextDue.equals(expectedDue)) {
            // A second tap / an older screen: the instalment it showed was already handled.
            return dao.occurrence(r.id, expectedDue) != null ? MarkResult.ALREADY_RECORDED : MarkResult.STALE;
        }
        // Same date, but the amount, account or kind the screen showed may have been edited (R12).
        if (r.revision != expectedRevision) return MarkResult.CHANGED;
        return null;
    }

    /**
     * Skips the instalment due {@code expectedDue} (only if it's still the one due and the
     * schedule is still revision {@code expectedRevision}, i.e. what the screen showed).
     */
    public MarkResult skipDue(long ruleId, LocalDate expectedDue, long expectedRevision) {
        return db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            MarkResult no = checkExpected(r, expectedDue, expectedRevision);
            if (no != null) return no;
            advance(r);
            r.promptedFor = null;
            dao.update(r);
            return MarkResult.RECORDED;
        });
    }

    /**
     * Records a scheduled payment the user confirmed. It settles exactly the instalment the screen
     * showed ({@code expectedDue}): if the schedule has moved on meanwhile (a double tap, an old
     * screen), nothing is written and the result says so. The entry gets the real amount and date
     * (createdAt = now, so the list shows when it was marked); then the rule moves on one period.
     * A late payment can never be counted as the next occurrence.
     */
    public MarkResult markRule(long ruleId, LocalDate expectedDue, long expectedRevision, long amount, LocalDate date) {
        return db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            MarkResult no = checkExpected(r, expectedDue, expectedRevision);
            if (no != null) return no;
            Txn posted = post(r, expectedDue, date, amount, 0);
            advance(r);
            r.promptedFor = null;
            dao.update(r);
            repair(date);
            return posted != null ? MarkResult.RECORDED : MarkResult.ALREADY_RECORDED;
        });
    }

    /**
     * Posts every instalment of a rule that's due up to {@code today}, on its own due date,
     * whatever its auto/ask setting. Used when the user chooses "Record them" for past payments.
     */
    public void recordDue(long ruleId, LocalDate today) {
        db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            if (r == null || !r.active) return;
            recordDueInTxn(r, today, 1200);
        });
    }

    /** In-transaction; any failure propagates so the caller's whole transaction rolls back. */
    private void recordDueInTxn(RecurringRule r, LocalDate today, int max) {
        if (!r.active || max <= 0) return;
        LocalDate earliest = null;
        for (LocalDate d : Recurrence.dueUpTo(r, today, max)) {
            post(r, d, d, r.amount, 0);
            if (earliest == null) earliest = d;
            advance(r);
        }
        if (earliest == null) return;
        dao.update(r);
        repair(earliest);
    }

    /**
     * "Not yet" for the instalment due {@code expectedDue}: stop asking; it waits in Scheduled
     * payments. Doesn't change the schedule's details or progress, so its revision stays.
     */
    public MarkResult answerNotYet(long ruleId, LocalDate expectedDue, long expectedRevision) {
        return db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            MarkResult no = checkExpected(r, expectedDue, expectedRevision);
            if (no != null) return no;
            r.promptedFor = r.nextDue;
            dao.update(r);
            return MarkResult.RECORDED;
        });
    }

    /**
     * Ends a subscription on {@code on}: nothing more is posted or asked. Only if it is still the
     * version the screen showed ({@code expectedRevision}); otherwise nothing changes (R12).
     */
    public MarkResult cancelRule(long ruleId, LocalDate on, long expectedRevision) {
        return db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            if (r == null) return MarkResult.MISSING;
            if (r.revision != expectedRevision) return MarkResult.CHANGED;
            if (!r.active) return MarkResult.MISSING;
            r.endDate = on;
            r.active = false;
            r.promptedFor = null;
            r.revision++;
            dao.update(r);
            return MarkResult.RECORDED;
        });
    }

    // ---------------------------------------------------------------- people (v2)

    public long savePerson(Person p) {
        TxnValidator.checkLength(p.name, TxnValidator.MAX_NAME, "The name");
        TxnValidator.checkLength(p.emoji, TxnValidator.MAX_EMOJI, "The icon");
        TxnValidator.checkLength(p.note, TxnValidator.MAX_NOTE, "The note");
        if (p.id == 0) {
            p.createdAt = AppClock.nowMillis();
            p.id = dao.insert(p);
        } else {
            dao.update(p);
        }
        return p.id;
    }

    /** Deletes a person with no history; otherwise archives them. Returns true if deleted. */
    public boolean deleteOrArchivePerson(Person p) {
        return db.runInTransaction(() -> {
            if (dao.txnCountForPerson(p.id) > 0 || dao.loanCountForPerson(p.id) > 0) {
                p.archived = true;
                dao.update(p);
                return false;
            }
            dao.delete(p);
            return true;
        });
    }

    // ---------------------------------------------------------------- loans (v2)

    /**
     * Creates a loan and, if {@code amountNow} > 0, the LEND entry taking that money out of
     * (account, fund) on {@code date}. Both happen together or not at all.
     */
    public long createLoan(Loan loan, long amountNow, Long accountId, Fund fund, LocalDate date, String note) {
        checkLoanText(loan);
        TxnValidator.checkLength(note, TxnValidator.MAX_NOTE, "The note");
        long originalId = loan.id;
        try {
            return db.runInTransaction(() -> {
                loan.createdAt = AppClock.nowMillis();
                loan.id = dao.insert(loan);
                if (amountNow > 0 && accountId != null) {
                    Txn t = new Txn();
                    t.type = TxType.LEND;
                    t.amount = amountNow;
                    t.date = date;
                    t.accountId = accountId;
                    t.fund = fund;
                    t.personId = loan.personId;
                    t.loanId = loan.id;
                    t.note = note;
                    insertValidated(t);
                    repair(date);
                }
                return loan.id;
            });
        } catch (RuntimeException e) {
            loan.id = originalId;
            throw e;
        }
    }

    public void saveLoan(Loan l) {
        checkLoanText(l);
        if (l.id == 0) createLoan(l, 0, null, Fund.MONTHLY, AppClock.today(), null);
        else dao.update(l);
    }

    /** Only loans without entries can be deleted; others should be closed. */
    public boolean deleteLoan(Loan l) {
        return db.runInTransaction(() -> {
            if (dao.txnCountForLoan(l.id) > 0) return false;
            dao.delete(l);
            return true;
        });
    }

    // ---------------------------------------------------------------- reset

    /** Erases all financial data. Cycle settings are kept; rollover tracking restarts. */
    public void wipeAll() {
        db.runInTransaction(() -> {
            dao.clearTxns();
            dao.clearRules();
            dao.clearBudgets();
            dao.clearValuations();
            dao.clearHoldings();
            dao.clearAccounts();
            dao.clearCategories();
            dao.clearLoans();
            dao.clearPersons();
            FinanceConfig c = config();
            c.lastClosedEnd = null;
            c.rolloverFrom = null;
            c.pendingRepairFrom = null;
            putConfig(c);
            Seeder.seedIfEmpty(dao);
            // The security log goes too: it must not outlive the data it describes. One
            // content-free marker remains so the erase itself is visible.
            dao.clearAudit();
            audit("erase", "ok", "All data in the app was erased (the earlier log was cleared too)");
        });
    }
}
