package com.kshitij.accounttracker.data;

import android.content.Context;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Ledger;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;

/**
 * All writes. Every method runs on the single background thread ({@code Bg}), so writes are
 * serialised, and multi-row changes run inside one database transaction (all or nothing).
 */
public final class Repository {
    private final AppDatabase db;
    private final AppDao dao;

    private Repository(Context c) {
        db = AppDatabase.get(c);
        dao = db.dao();
    }

    public static Repository of(Context c) {
        return new Repository(c);
    }

    // ---------------------------------------------------------------- accounts

    /** Creates an account with opening balances per fund (as system adjustments dated today). */
    public long createAccount(Account a, long monthly, long savings, long invest) {
        final long[] id = new long[1];
        db.runInTransaction(() -> {
            a.createdAt = System.currentTimeMillis();
            id[0] = dao.insert(a);
            opening(id[0], Fund.MONTHLY, monthly);
            opening(id[0], Fund.SAVINGS, savings);
            opening(id[0], Fund.INVEST, invest);
        });
        return id[0];
    }

    private void opening(long accountId, Fund fund, long amount) {
        if (amount == 0) return;
        Txn t = new Txn();
        t.type = TxType.ADJUST;
        t.amount = amount;
        t.accountId = accountId;
        t.fund = fund;
        t.date = LocalDate.now();
        t.note = "Opening balance";
        t.system = true;
        t.createdAt = System.currentTimeMillis();
        dao.insert(t);
    }

    public void updateAccount(Account a) {
        dao.update(a);
    }

    /** Sets a fund's balance to {@code target} by posting the difference as an adjustment. */
    public void setFundBalance(long accountId, Fund fund, long target, String note) {
        db.runInTransaction(() -> {
            long current = new Ledger(dao.txns()).balance(accountId, fund);
            long delta = target - current;
            if (delta == 0) return;
            Txn t = new Txn();
            t.type = TxType.ADJUST;
            t.amount = delta;
            t.accountId = accountId;
            t.fund = fund;
            t.date = LocalDate.now();
            t.note = note == null ? "Balance correction" : note;
            t.createdAt = System.currentTimeMillis();
            dao.insert(t);
        });
    }

    /**
     * Deletes the account, every entry touching it, and its scheduled payments. Refuses (returns
     * false) when the account has loan or others'-money entries: deleting those would silently
     * change what people owe you or what you hold for them.
     */
    public boolean deleteAccount(long accountId) {
        if (dao.peopleTxnCountForAccount(accountId) > 0) return false;
        db.runInTransaction(() -> {
            dao.deleteTxnsForAccount(accountId);
            dao.deleteRulesForAccount(accountId);
            dao.unlinkHoldings(accountId);
            dao.deleteAccount(accountId);
        });
        return true;
    }

    public int txnCountForAccount(long id) {
        return dao.txnCountForAccount(id);
    }

    // ---------------------------------------------------------------- transactions

    public void saveTxn(Txn t) {
        db.runInTransaction(() -> {
            if (t.id == 0) {
                t.createdAt = System.currentTimeMillis();
                // Keep the new id: a repeated save then updates instead of inserting a duplicate.
                t.id = dao.insert(t);
            } else {
                Txn old = dao.txn(t.id);
                if (old != null) applyHoldingValue(old, -1);
                dao.update(t);
            }
            applyHoldingValue(t, +1);
        });
    }

    public void deleteTxn(Txn t) {
        db.runInTransaction(() -> {
            Txn old = dao.txn(t.id);
            if (old == null) return;
            applyHoldingValue(old, -1);
            dao.delete(old);
        });
    }

    /**
     * If a holding's market value is being tracked by hand, money put in raises it and money taken
     * out lowers it, so the value stays sensible between manual updates.
     */
    private void applyHoldingValue(Txn t, int sign) {
        if (t.holdingId == null || (t.type != TxType.INVEST && t.type != TxType.REDEEM)) return;
        Holding h = dao.holding(t.holdingId);
        if (h == null || h.currentValue == null) return;
        long delta = (t.type == TxType.INVEST ? t.amount : -t.amount) * sign;
        // No clamping here: applying and later reversing an entry must cancel out exactly.
        // (A negative value can only appear transiently; the UI shows it as is.)
        h.currentValue = h.currentValue + delta;
        dao.update(h);
    }

    // ---------------------------------------------------------------- categories

    public long saveCategory(Category c) {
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
        if (b.id == 0) {
            b.createdAt = System.currentTimeMillis();
            b.id = dao.insert(b);
        } else {
            dao.update(b);
        }
    }

    public void deleteBudget(Budget b) {
        dao.delete(b);
    }

    // ---------------------------------------------------------------- holdings

    public long saveHolding(Holding h) {
        // Store the new id so a repeated save updates instead of inserting a duplicate.
        if (h.id == 0) h.id = dao.insert(h);
        else dao.update(h);
        return h.id;
    }

    /** Only holdings with no history can be deleted; others should be closed. */
    public boolean deleteHolding(Holding h) {
        if (dao.txnCountForHolding(h.id) > 0) return false;
        db.runInTransaction(() -> {
            for (RecurringRule r : dao.rules()) {
                if (r.holdingId != null && r.holdingId == h.id) dao.delete(r);
            }
            dao.delete(h);
        });
        return true;
    }

    public void updateHoldingValue(long holdingId, Long value) {
        Holding h = dao.holding(holdingId);
        if (h == null) return;
        h.currentValue = value;
        h.valueUpdated = LocalDate.now();
        dao.update(h);
    }

    // ---------------------------------------------------------------- scheduled payments

    /**
     * @param recomputeNextDue true to set {@code nextDue} to the first due date on/after the start
     *                         date; false keeps the caller's {@code nextDue}.
     */
    public void saveRule(RecurringRule r, boolean recomputeNextDue) {
        if (recomputeNextDue) {
            r.nextDue = Recurrence.firstDue(r.startDate, r.freq, r.anchorDay);
        }
        r.active = !Recurrence.isExhausted(r) && r.active;
        if (r.id == 0) r.id = dao.insert(r);
        else dao.update(r);
    }

    public void deleteRule(RecurringRule r) {
        dao.delete(r);
    }

    /** Posts the rule's due instalment now (on its due date) and moves it to the next date. */
    public void payDue(long ruleId) {
        db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            if (r == null || !r.active) return;
            post(r, r.nextDue);
            advance(r);
            dao.update(r);
        });
    }

    public void skipDue(long ruleId) {
        db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            if (r == null || !r.active) return;
            advance(r);
            dao.update(r);
        });
    }

    void advance(RecurringRule r) {
        r.nextDue = Recurrence.next(r.nextDue, r.freq, r.anchorDay);
        if (r.remaining != null) r.remaining = r.remaining - 1;
        if (Recurrence.isExhausted(r)) r.active = false;
    }

    void post(RecurringRule r, LocalDate date) {
        Txn t = new Txn();
        t.type = r.kind;
        t.amount = r.amount;
        t.date = date;
        t.accountId = r.accountId;
        t.fund = r.fund;
        t.recurringId = r.id;
        t.note = r.name;
        t.createdAt = System.currentTimeMillis();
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
        dao.insert(t);
        applyHoldingValue(t, +1);
    }

    /**
     * Records a scheduled payment that the user confirmed: posted with the given amount and date
     * (createdAt = now, so the list shows when it was marked), then the rule moves on one period.
     */
    public void markRule(long ruleId, long amount, LocalDate date) {
        db.runInTransaction(() -> {
            RecurringRule r = dao.rule(ruleId);
            if (r == null || !r.active) return;
            long original = r.amount;
            r.amount = amount;
            post(r, date);
            r.amount = original;
            advance(r);
            r.promptedFor = null;
            dao.update(r);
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
            for (LocalDate d : Recurrence.dueUpTo(r, today, 1200)) {
                post(r, d);
                advance(r);
            }
            dao.update(r);
        });
    }

    /** "Not yet": stop asking for this due date; it waits in Scheduled payments. */
    public void answerNotYet(long ruleId) {
        RecurringRule r = dao.rule(ruleId);
        if (r == null) return;
        r.promptedFor = r.nextDue;
        dao.update(r);
    }

    /** Ends a subscription today: nothing more is posted or asked. */
    public void cancelRule(long ruleId, LocalDate on) {
        RecurringRule r = dao.rule(ruleId);
        if (r == null) return;
        r.endDate = on;
        r.active = false;
        r.promptedFor = null;
        dao.update(r);
    }

    // ---------------------------------------------------------------- people (v2)

    public long savePerson(Person p) {
        if (p.id == 0) {
            p.createdAt = System.currentTimeMillis();
            p.id = dao.insert(p);
        } else {
            dao.update(p);
        }
        return p.id;
    }

    /** Deletes a person with no history; otherwise archives them. Returns true if deleted. */
    public boolean deleteOrArchivePerson(Person p) {
        if (dao.txnCountForPerson(p.id) > 0 || dao.loanCountForPerson(p.id) > 0) {
            p.archived = true;
            dao.update(p);
            return false;
        }
        dao.delete(p);
        return true;
    }

    // ---------------------------------------------------------------- loans (v2)

    /**
     * Creates a loan and, if {@code amountNow} > 0, the LEND entry taking that money out of
     * (account, fund) on {@code date}. Both happen together or not at all.
     */
    public long createLoan(Loan loan, long amountNow, Long accountId, Fund fund, LocalDate date, String note) {
        final long[] id = new long[1];
        db.runInTransaction(() -> {
            loan.createdAt = System.currentTimeMillis();
            id[0] = dao.insert(loan);
            loan.id = id[0];
            if (amountNow > 0 && accountId != null) {
                Txn t = new Txn();
                t.type = TxType.LEND;
                t.amount = amountNow;
                t.date = date;
                t.accountId = accountId;
                t.fund = fund;
                t.personId = loan.personId;
                t.loanId = id[0];
                t.note = note;
                t.createdAt = System.currentTimeMillis();
                dao.insert(t);
            }
        });
        return id[0];
    }

    public void saveLoan(Loan l) {
        if (l.id == 0) createLoan(l, 0, null, Fund.MONTHLY, LocalDate.now(), null);
        else dao.update(l);
    }

    /** Only loans without entries can be deleted; others should be closed. */
    public boolean deleteLoan(Loan l) {
        if (dao.txnCountForLoan(l.id) > 0) return false;
        dao.delete(l);
        return true;
    }

    AppDatabase db() {
        return db;
    }

    AppDao dao() {
        return dao;
    }

    // ---------------------------------------------------------------- reset

    public void wipeAll() {
        db.runInTransaction(() -> {
            dao.clearTxns();
            dao.clearRules();
            dao.clearBudgets();
            dao.clearHoldings();
            dao.clearAccounts();
            dao.clearCategories();
            dao.clearLoans();
            dao.clearPersons();
            Seeder.seedIfEmpty(dao);
        });
    }
}
