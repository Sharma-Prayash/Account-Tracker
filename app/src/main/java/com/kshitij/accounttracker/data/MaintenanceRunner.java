package com.kshitij.accounttracker.data;

import android.content.Context;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Ledger;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Runs after every unlock (on the background thread):
 * <ol>
 *   <li>posts scheduled payments that fell due (SIPs, RDs, subscriptions, salary…), and</li>
 *   <li>closes finished salary cycles: unspent Monthly money moves to Savings (if enabled).</li>
 * </ol>
 * Both steps are idempotent: a rule's {@code nextDue} and {@code lastClosedEnd} record progress.
 */
public final class MaintenanceRunner {
    /** Safety cap so a corrupt rule can never loop forever. */
    private static final int MAX_POSTS_PER_RULE = 400;
    private static final int MAX_CYCLES = 240;

    private MaintenanceRunner() {}

    public static void run(Context c) {
        Repository repo = Repository.of(c);
        AppDao dao = repo.dao();
        Settings settings = Settings.of(c);
        LocalDate today = LocalDate.now();

        final LocalDate[] closedThrough = new LocalDate[1];
        repo.db().runInTransaction(() -> {
            Seeder.seedIfEmpty(dao);
            postDueRules(repo, dao, today);
            closedThrough[0] = closeCycles(dao, settings, today);
        });
        // Only record progress once the transaction has committed: if it rolled back, the
        // rollover will simply be retried next time.
        if (closedThrough[0] != null) settings.setLastClosedEnd(closedThrough[0]);
    }

    private static void postDueRules(Repository repo, AppDao dao, LocalDate today) {
        for (RecurringRule r : dao.rules()) {
            if (!r.active || !r.autoPost) continue;
            List<LocalDate> due = Recurrence.dueUpTo(r, today, MAX_POSTS_PER_RULE);
            if (due.isEmpty()) {
                if (Recurrence.isExhausted(r)) {
                    r.active = false;
                    dao.update(r);
                }
                continue;
            }
            for (LocalDate d : due) {
                repo.post(r, d);
                repo.advance(r);
            }
            dao.update(r);
        }
    }

    /** @return the new "closed through" date to store, or null if unchanged */
    private static LocalDate closeCycles(AppDao dao, Settings settings, LocalDate today) {
        List<Txn> txns = dao.txns();
        Set<Long> salaryCats = Snapshot.salaryCategoryIds(dao.categories());
        CycleCalculator calc = settings.calculator(Snapshot.salaryDates(txns, salaryCats));
        LocalDate lastClosed = settings.lastClosedEnd();
        if (lastClosed == null) {
            // First run: start tracking from the current cycle, don't sweep history.
            return calc.cycleFor(today).start.minusDays(1);
        }
        // Carry-forward mode walks the same finished cycles but moves no money, so the progress
        // marker never gets ahead of a cycle whose end a late salary could still move.
        boolean sweep = Settings.ROLLOVER_SAVINGS.equals(settings.rollover());
        LocalDate closed = null;
        List<Account> accounts = dao.accounts();
        Cycle c = calc.cycleFor(lastClosed.plusDays(1));
        int guard = 0;
        while (c.end.isBefore(today) && calc.endIsFinal(c, today) && guard++ < MAX_CYCLES) {
            if (!sweep) {
                closed = c.end;
                c = calc.next(c);
                continue;
            }
            Ledger atEnd = new Ledger(txns, c.end);
            // Sweep only the net leftover: a credit card's negative Monthly balance (spent but not
            // yet paid) offsets the bank's positive one.
            long remainingToSweep = atEnd.fundTotal(Fund.MONTHLY);
            for (Account a : accounts) {
                if (remainingToSweep <= 0) break;
                long left = Math.min(atEnd.balance(a.id, Fund.MONTHLY), remainingToSweep);
                if (left <= 0) continue;
                remainingToSweep -= left;
                Txn t = new Txn();
                t.type = TxType.TRANSFER;
                t.amount = left;
                t.date = c.end;
                t.accountId = a.id;
                t.fund = Fund.MONTHLY;
                t.toAccountId = a.id;
                t.toFund = Fund.SAVINGS;
                t.note = "Unspent from cycle " + c.label() + " moved to savings";
                t.system = true;
                t.createdAt = System.currentTimeMillis();
                t.id = dao.insert(t);
                txns.add(t);
            }
            closed = c.end;
            c = calc.next(c);
        }
        return closed;
    }
}
