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
import com.kshitij.accounttracker.domain.BudgetProgress;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.CycleStats;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.HoldingType;
import com.kshitij.accounttracker.domain.InterestCalculator;
import com.kshitij.accounttracker.domain.Ledger;
import com.kshitij.accounttracker.domain.LoanCalculator;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything in the database, loaded at once (on a background thread) plus derived numbers.
 * Personal ledgers are small (tens of thousands of rows at most), so computing in memory keeps all
 * money logic in plain, testable Java instead of SQL.
 */
public final class Snapshot {
    public final LocalDate today = LocalDate.now();
    public final List<Account> accounts;
    public final List<Category> categories;
    public final List<Txn> txns;
    public final List<Holding> holdings;
    public final List<Budget> budgets;
    public final List<RecurringRule> rules;
    public final List<Person> persons;
    public final List<Loan> loans;
    public final Map<Long, Person> personById = new HashMap<>();
    public final Map<Long, Loan> loanById = new HashMap<>();

    public final Map<Long, Account> accountById = new HashMap<>();
    public final Map<Long, Category> categoryById = new HashMap<>();
    public final Map<Long, Holding> holdingById = new HashMap<>();
    public final Map<Long, List<Category>> children = new HashMap<>();
    public final Set<Long> salaryCategoryIds = new HashSet<>();
    public final Ledger ledger;
    public final CycleCalculator calc;

    private Snapshot(AppDao dao, Settings settings) {
        accounts = dao.accounts();
        categories = dao.categories();
        txns = dao.txns();
        holdings = dao.holdings();
        budgets = dao.budgets();
        rules = dao.rules();
        persons = dao.persons();
        loans = dao.loans();
        for (Person p : persons) personById.put(p.id, p);
        for (Loan l : loans) loanById.put(l.id, l);
        for (Account a : accounts) accountById.put(a.id, a);
        for (Holding h : holdings) holdingById.put(h.id, h);
        salaryCategoryIds.addAll(salaryCategoryIds(categories));
        for (Category c : categories) {
            categoryById.put(c.id, c);
            if (c.parentId != null) {
                List<Category> list = children.get(c.parentId);
                if (list == null) {
                    list = new ArrayList<>();
                    children.put(c.parentId, list);
                }
                list.add(c);
            }
        }
        ledger = new Ledger(txns);
        calc = settings.calculator(salaryDates(txns, salaryCategoryIds));
    }

    public static Snapshot load(Context c) {
        return new Snapshot(AppDatabase.get(c).dao(), Settings.of(c));
    }

    /**
     * Salary categories plus their subcategories. Shared by the UI and the rollover so both always
     * agree on where a cycle starts.
     */
    public static Set<Long> salaryCategoryIds(List<Category> categories) {
        Set<Long> out = new HashSet<>();
        for (Category c : categories) if (c.isSalary) out.add(c.id);
        for (Category c : categories) {
            if (c.parentId != null && out.contains(c.parentId)) out.add(c.id);
        }
        return out;
    }

    public static List<LocalDate> salaryDates(List<Txn> txns, Set<Long> salaryCats) {
        List<LocalDate> out = new ArrayList<>();
        for (Txn t : txns) {
            if (t.type == TxType.INCOME && t.categoryId != null && salaryCats.contains(t.categoryId)) out.add(t.date);
        }
        return out;
    }

    // ---- lookups

    public List<Account> activeAccounts() {
        List<Account> out = new ArrayList<>();
        for (Account a : accounts) if (!a.archived) out.add(a);
        return out;
    }

    public String accountName(Long id) {
        if (id == null) return "—";
        Account a = accountById.get(id);
        return a == null ? "Deleted account" : a.name;
    }

    public Category category(Long id) {
        return id == null ? null : categoryById.get(id);
    }

    public Category topCategory(Long id) {
        Category c = category(id);
        if (c != null && c.parentId != null) {
            Category p = categoryById.get(c.parentId);
            if (p != null) return p;
        }
        return c;
    }

    public String categoryLabel(Long id) {
        Category c = category(id);
        if (c == null) return null;
        if (c.parentId != null) {
            Category p = categoryById.get(c.parentId);
            if (p != null) return p.name + " › " + c.name;
        }
        return c.name;
    }

    /** Top-level categories of a kind, archived ones excluded. */
    public List<Category> topLevel(TxType kind) {
        List<Category> out = new ArrayList<>();
        for (Category c : categories) if (c.kind == kind && c.parentId == null && !c.archived) out.add(c);
        return out;
    }

    public List<Category> childrenOf(long id) {
        List<Category> list = children.get(id);
        List<Category> out = new ArrayList<>();
        if (list != null) for (Category c : list) if (!c.archived) out.add(c);
        return out;
    }

    /** Adds every subcategory of the given categories. */
    public Set<Long> expand(Set<Long> ids) {
        Set<Long> out = new HashSet<>(ids);
        for (Long id : ids) {
            List<Category> list = children.get(id);
            if (list != null) for (Category c : list) out.add(c.id);
        }
        return out;
    }

    // ---- cycles & budgets

    public Cycle currentCycle() {
        return calc.cycleFor(today);
    }

    public CycleStats stats(Cycle c) {
        return CycleStats.compute(txns, c, salaryCategoryIds);
    }

    public Cycle budgetPeriod(Budget b) {
        if (Budget.PERIOD_CUSTOM.equals(b.period) && b.startDate != null && b.endDate != null
                && !b.endDate.isBefore(b.startDate)) {
            return new Cycle(b.startDate, b.endDate);
        }
        return currentCycle();
    }

    public BudgetProgress progress(Budget b) {
        return BudgetProgress.compute(txns, expand(b.categorySet()), budgetPeriod(b), b.limitAmount, today);
    }

    /** Expenses by top-level category in a period, largest first. */
    public LinkedHashMap<Category, Long> expenseBreakdown(Cycle period) {
        Map<Long, Long> sums = new HashMap<>();
        long uncategorised = 0;
        for (Txn t : txns) {
            if (t.type != TxType.EXPENSE || !period.contains(t.date)) continue;
            Category top = topCategory(t.categoryId);
            if (top == null) {
                uncategorised += t.amount;
                continue;
            }
            Long cur = sums.get(top.id);
            sums.put(top.id, (cur == null ? 0 : cur) + t.amount);
        }
        List<Map.Entry<Long, Long>> entries = new ArrayList<>(sums.entrySet());
        entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        LinkedHashMap<Category, Long> out = new LinkedHashMap<>();
        for (Map.Entry<Long, Long> e : entries) out.put(categoryById.get(e.getKey()), e.getValue());
        if (uncategorised > 0) {
            Category none = new Category();
            none.id = -1;
            none.name = "Uncategorised";
            none.emoji = "❔";
            none.color = 0xFF94A3B8;
            out.put(none, uncategorised);
        }
        return out;
    }

    // ---- investments

    public static final class HoldingStats {
        public long invested;
        public long redeemed;
        public long value;
        /** Interest-based estimate for RD/FD/PPF with a rate set, else null. */
        public Long estimated;
        public Long maturityEstimate;
        public final List<InterestCalculator.Deposit> deposits = new ArrayList<>();

        public long gain() {
            return value + redeemed - invested;
        }

        public double gainPct() {
            return invested <= 0 ? 0 : (gain() * 100.0) / invested;
        }
    }

    public HoldingStats holdingStats(Holding h) {
        HoldingStats s = new HoldingStats();
        List<Txn> chronological = new ArrayList<>();
        for (Txn t : txns) if (t.holdingId != null && t.holdingId == h.id) chronological.add(0, t);
        if (h.openingInvested > 0) {
            s.invested += h.openingInvested;
            s.deposits.add(new InterestCalculator.Deposit(h.startDate != null ? h.startDate : today, h.openingInvested));
        }
        for (Txn t : chronological) {
            if (t.type == TxType.INVEST) {
                s.invested += t.amount;
                s.deposits.add(new InterestCalculator.Deposit(t.date, t.amount));
            } else if (t.type == TxType.REDEEM) {
                s.redeemed += t.amount;
            }
        }
        if (h.type.hasInterest() && h.rateBp > 0) {
            int times = h.type == HoldingType.PPF ? 1 : 4;
            LocalDate on = (h.maturityDate != null && today.isAfter(h.maturityDate)) ? h.maturityDate : today;
            s.estimated = Math.max(0, InterestCalculator.valueAt(s.deposits, h.rateBp, times, on) - s.redeemed);
            if (h.maturityDate != null) {
                RecurringRule rd = activeRuleFor(h.id);
                if (rd != null && h.type == HoldingType.RD && rd.freq == Freq.MONTHLY) {
                    int count = rd.remaining != null ? rd.remaining : Integer.MAX_VALUE;
                    s.maturityEstimate = InterestCalculator.rdMaturity(s.deposits, rd.amount, rd.nextDue, count,
                            rd.anchorDay, h.rateBp, h.maturityDate);
                } else {
                    s.maturityEstimate = InterestCalculator.valueAt(s.deposits, h.rateBp, times, h.maturityDate);
                }
            }
        }
        if (h.currentValue != null) s.value = h.currentValue;
        else if (s.estimated != null) s.value = s.estimated;
        else s.value = Math.max(0, s.invested - s.redeemed);
        return s;
    }

    public RecurringRule activeRuleFor(long holdingId) {
        for (RecurringRule r : rules) {
            if (r.active && r.holdingId != null && r.holdingId == holdingId) return r;
        }
        return null;
    }

    /** Total balance (all accounts, all funds) at the end of each day from {@code from} to {@code to}. */
    public long[] dailyTotals(LocalDate from, LocalDate to) {
        int days = (int) java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1;
        if (days <= 0) return new long[0];
        long[] delta = new long[days];
        long start = 0;
        for (Txn t : txns) {
            long e = totalEffect(t);
            if (e == 0) continue;
            if (t.date.isBefore(from)) start += e;
            else if (!t.date.isAfter(to)) delta[(int) java.time.temporal.ChronoUnit.DAYS.between(from, t.date)] += e;
        }
        long[] out = new long[days];
        long run = start;
        for (int i = 0; i < days; i++) {
            run += delta[i];
            out[i] = run;
        }
        return out;
    }

    /** Effect on the grand total. Transfers are between your own accounts, so they net to zero. */
    public static long totalEffect(Txn t) {
        return t.type.totalEffect(t.amount);
    }

    // ---- people, loans, others' money (v2)

    public String personName(Long id) {
        if (id == null) return "someone";
        Person p = personById.get(id);
        return p == null ? "Deleted person" : p.name;
    }

    public List<Txn> loanEntries(long loanId) {
        List<Txn> out = new ArrayList<>();
        for (Txn t : txns) if (t.loanId != null && t.loanId == loanId) out.add(t);
        return out;
    }

    public LoanCalculator.Status loanStatus(Loan l) {
        return LoanCalculator.compute(l, loanEntries(l.id), today);
    }

    public List<Loan> loansOf(long personId) {
        List<Loan> out = new ArrayList<>();
        for (Loan l : loans) if (l.personId == personId) out.add(l);
        return out;
    }

    /** What a person owes you across their open loans (principal + interest due). */
    public long owedBy(long personId) {
        long sum = 0;
        for (Loan l : loansOf(personId)) if (!l.closed) sum += loanStatus(l).totalDue();
        return sum;
    }

    /** Total still owed to you by everyone (open loans). */
    public long totalLentOutstanding() {
        long sum = 0;
        for (Loan l : loans) if (!l.closed) sum += loanStatus(l).totalDue();
        return sum;
    }

    /** Signed effect of an entry on the money you hold for its person. */
    public static long heldEffect(Txn t) {
        switch (t.type) {
            case HOLD_IN:
            case HOLD_MARK:
                return t.amount;
            case HOLD_OUT:
            case HOLD_RELEASE:
                return -t.amount;
            default:
                return 0;
        }
    }

    /** Money of this person that you hold, optionally in one account only. */
    public long heldFor(long personId, Long accountId) {
        long sum = 0;
        for (Txn t : txns) {
            if (t.personId == null || t.personId != personId) continue;
            if (accountId != null && t.accountId != accountId) continue;
            sum += heldEffect(t);
        }
        return sum;
    }

    /** Per person, the money held for them in one account (non-zero only), largest first. */
    public LinkedHashMap<Person, Long> heldInAccount(long accountId) {
        Map<Long, Long> sums = new HashMap<>();
        for (Txn t : txns) {
            if (t.personId == null || t.accountId != accountId) continue;
            long e = heldEffect(t);
            if (e == 0) continue;
            Long cur = sums.get(t.personId);
            sums.put(t.personId, (cur == null ? 0 : cur) + e);
        }
        List<Map.Entry<Long, Long>> entries = new ArrayList<>(sums.entrySet());
        entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        LinkedHashMap<Person, Long> out = new LinkedHashMap<>();
        for (Map.Entry<Long, Long> e : entries) {
            if (e.getValue() == 0) continue;
            Person p = personById.get(e.getKey());
            if (p == null) {
                p = new Person();
                p.id = e.getKey();
                p.name = "Deleted person";
            }
            out.put(p, e.getValue());
        }
        return out;
    }

    /** Your own money: everything in accounts minus what you hold for others. */
    public long ownCash() {
        return ledger.total() - ledger.fundTotal(com.kshitij.accounttracker.domain.Fund.HELD);
    }

    public List<Txn> txnsForPerson(long personId) {
        List<Txn> out = new ArrayList<>();
        for (Txn t : txns) if (t.personId != null && t.personId == personId) out.add(t);
        return out;
    }

    /** Rules confirmed by hand that are due and not yet answered. */
    public List<RecurringRule> rulesNeedingAnswer() {
        List<RecurringRule> out = new ArrayList<>();
        for (RecurringRule r : rules) {
            if (!r.active || r.autoPost || r.nextDue.isAfter(today)) continue;
            if (r.promptedFor != null && !r.promptedFor.isBefore(r.nextDue)) continue;
            out.add(r);
        }
        return out;
    }

    /** Rules confirmed by hand whose instalment is due (answered "not yet" or not). */
    public boolean isWaiting(RecurringRule r) {
        return r.active && !r.autoPost && !r.nextDue.isAfter(today);
    }

    public List<Txn> txnsFor(long accountId) {
        List<Txn> out = new ArrayList<>();
        for (Txn t : txns) {
            if (t.accountId == accountId || (t.toAccountId != null && t.toAccountId == accountId)) out.add(t);
        }
        return out;
    }
}
