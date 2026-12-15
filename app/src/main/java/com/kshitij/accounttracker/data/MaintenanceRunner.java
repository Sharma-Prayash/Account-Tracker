package com.kshitij.accounttracker.data;

import android.content.Context;

import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.TxnValidator;
import com.kshitij.accounttracker.reminder.Reminders;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Runs after every unlock (on the background thread), in ONE transaction:
 * <ol>
 *   <li>posts scheduled payments that fell due and are set to "record automatically" (each one
 *       marked unverified until you confirm it, since a due date is no proof the debit
 *       succeeded). Ask-first schedules are never posted here: the app asks you on unlock;</li>
 *   <li>closes finished salary cycles: unspent Monthly money moves to Savings (if enabled), and
 *       the progress marker is saved in the same transaction as the moves.</li>
 * </ol>
 * Both steps are idempotent: running twice posts nothing twice (one entry per schedule
 * occurrence, enforced by a unique index) and moves nothing twice.
 */
public final class MaintenanceRunner {
    /** Per rule and run. A larger backlog simply continues on the next unlock. */
    static final int MAX_POSTS_PER_RULE_PER_RUN = 5000;
    private static final int BATCH = 400;

    private MaintenanceRunner() {}

    public static final class Result {
        public int posted;
        public int failedRules;
        public boolean backlogLeft;
        /** A finished cycle couldn't be closed because it would change a closed account. */
        public boolean rolloverBlocked;
    }

    public static Result run(Context c) {
        long t0 = Perf.start();
        Repository repo = Repository.of(c);
        AppDao dao = repo.dao();
        LocalDate today = AppClock.today();
        Result res = repo.db().runInTransaction(() -> {
            Result r = new Result();
            FinanceConfig cfg = repo.config();
            Seeder.seedIfEmpty(dao);
            LocalDate earliestPosted = postDueRules(repo, dao, today, r);
            closeCycles(repo, cfg, today, earliestPosted, r);
            return r;
        });
        FinanceConfig cfg = repo.config();
        Money.setSymbol(cfg.currency);
        Reminders.update(c, upcomingDays(dao.rules(), today));
        Perf.log("maintenance", t0, res.posted + " posted");
        return res;
    }

    /** @return the earliest date posted, or null */
    private static LocalDate postDueRules(Repository repo, AppDao dao, LocalDate today, Result res) {
        LocalDate earliest = null;
        for (RecurringRule r : dao.rules()) {
            if (!r.active || !r.autoPost) continue;
            boolean changed = false;
            int count = 0;
            outer:
            while (count < MAX_POSTS_PER_RULE_PER_RUN) {
                List<LocalDate> due = Recurrence.dueUpTo(r, today, BATCH);
                if (due.isEmpty()) break;
                for (LocalDate d : due) {
                    Txn posted;
                    try {
                        posted = repo.post(r, d, d, r.amount, Txn.FLAG_UNVERIFIED);
                    } catch (TxnValidator.Problem p) {
                        // e.g. its investment was deleted: leave it due, say so, carry on with the rest.
                        repo.audit("schedule", "failed", "A scheduled payment couldn't be recorded"); // content-free
                        res.failedRules++;
                        break outer;
                    }
                    // A duplicate (already recorded) still moves the schedule on, but isn't counted as new.
                    if (posted != null) {
                        if (earliest == null || d.isBefore(earliest)) earliest = d;
                        res.posted++;
                    }
                    repo.advance(r);
                    changed = true;
                    count++;
                }
            }
            if (count >= MAX_POSTS_PER_RULE_PER_RUN && !Recurrence.dueUpTo(r, today, 1).isEmpty()) res.backlogLeft = true;
            if (!changed && Recurrence.isExhausted(r) && r.active) {
                r.active = false;
                r.revision++;
                changed = true;
            }
            if (changed) dao.update(r);
        }
        return earliest;
    }

    private static void closeCycles(Repository repo, FinanceConfig cfg, LocalDate today, LocalDate earliestPosted, Result res) {
        if (cfg.lastClosedEnd == null) {
            // First run (or settings changed): start tracking from the current cycle; history is not swept.
            List<Txn> rows = repo.dao().txns();
            CycleCalculator calc = new CycleCalculator(cfg.cycleStartDay, cfg.salaryDriven,
                    Snapshot.salaryDates(rows, Snapshot.salaryCategoryIds(repo.dao().categories()), today));
            LocalDate start = calc.cycleFor(today).start.minusDays(1);
            // Never restart before a move already stored (e.g. the cycle day just changed): those
            // cycles keep what they moved, and are never recalculated or swept twice.
            for (Txn t : rows) if (t.cycleEnd != null && t.cycleEnd.isAfter(start)) start = t.cycleEnd;
            cfg.lastClosedEnd = start;
            cfg.rolloverFrom = start;
            cfg.pendingRepairFrom = null; // tracking restarts here; earlier cycles are never recalculated
            cfg.revision++;
            cfg.updatedAt = AppClock.nowMillis();
            repo.dao().putConfig(cfg);
            return;
        }
        // A posted instalment inside an already closed cycle (a long-unopened app, an edited
        // schedule) changes that cycle's leftover: recalculate from there. So does a correction
        // that was blocked on an earlier run (R8): it is stored, so it can't be forgotten once the
        // instalment that caused it is in. Otherwise just close the cycles that finished since.
        LocalDate from = cfg.lastClosedEnd.plusDays(1);
        LocalDate repairFrom = earliestPosted;
        if (cfg.pendingRepairFrom != null && (repairFrom == null || cfg.pendingRepairFrom.isBefore(repairFrom))) {
            repairFrom = cfg.pendingRepairFrom;
        }
        boolean repairing = repairFrom != null && repairFrom.isBefore(from);
        if (repairing) from = repairFrom;
        try {
            // On success this also clears the stored marker (the range it covers includes it).
            repo.reconcileAndApply(cfg, from, repairing);
        } catch (TxnValidator.Problem p) {
            // The recalculation would change a CLOSED account's funds. Nothing was written (the
            // check runs first). The posted instalments and schedule progress are still saved, so
            // the day the correction must start from is saved WITH them, in this transaction; it
            // is applied when that account is reopened (or on a later run). Logged, content-free.
            if (repairing) {
                repo.notePendingRepair(cfg, from);
                // Cycles that finished since are still closed normally, so one blocked correction
                // never stops later rollovers. The marker stays (it is before this start), and the
                // later recalculation from it redoes these cycles too.
                try {
                    repo.reconcileAndApply(cfg, cfg.lastClosedEnd.plusDays(1), false);
                } catch (TxnValidator.Problem alsoBlocked) {
                    // nothing was written; tried again on the next run
                }
            }
            repo.audit("rollover", "blocked", "A cycle couldn't be closed because it would change a closed account");
            res.rolloverBlocked = true;
        }
    }

    /**
     * Upcoming due days (no names, no amounts) for the generic reminders. Uses the same rules as
     * posting: overdue occurrences use up "payments left" first, then only future days are kept,
     * and never more than the payments left or past the end date.
     */
    public static List<LocalDate> upcomingDays(List<RecurringRule> rules, LocalDate today) {
        TreeSet<LocalDate> days = new TreeSet<>();
        LocalDate horizon = today.plusDays(120);
        for (RecurringRule r : rules) {
            if (!r.active) continue;
            int left = r.remaining == null ? Integer.MAX_VALUE : r.remaining;
            LocalDate d = r.nextDue;
            int guard = 0;
            while (left > 0 && !d.isAfter(horizon) && guard++ < 400) {
                if (r.endDate != null && d.isAfter(r.endDate)) break;
                if (d.isAfter(today)) days.add(d);
                left--; // an overdue occurrence still uses one up
                d = Recurrence.next(d, r.freq, r.anchorDay);
            }
        }
        List<LocalDate> out = new ArrayList<>(days);
        return out.size() > 60 ? out.subList(0, 60) : out;
    }
}
