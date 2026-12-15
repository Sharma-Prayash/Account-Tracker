package com.kshitij.accounttracker.data;

import android.content.Context;

import com.kshitij.accounttracker.data.entity.Account;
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
import com.kshitij.accounttracker.domain.BudgetProgress;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.CycleStats;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.HoldingType;
import com.kshitij.accounttracker.domain.HoldingValue;
import com.kshitij.accounttracker.domain.InterestCalculator;
import com.kshitij.accounttracker.domain.Ledger;
import com.kshitij.accounttracker.domain.LoanCalculator;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.domain.TxnValidator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything in the database, loaded at once (on a background thread) plus derived numbers.
 *
 * <p><b>Balance definitions</b> (the same for every screen):
 * <ul>
 *   <li>{@link #today} comes from {@link AppClock}.</li>
 *   <li><b>Completed</b> entries are those dated today or earlier ({@link #effective}).
 *       {@link #ledger} — every current balance, the cycle card, budgets, investments, loans and
 *       balance corrections — counts only these.</li>
 *   <li><b>Planned</b> entries are dated after today ({@link #planned}). They appear in lists and
 *       in the forecast ({@link #projected}) only.</li>
 *   <li><b>Own cash</b> = all accounts minus Others' money. Transfers between your accounts net to
 *       zero. Amounts are whole paise (long), never floating point.</li>
 * </ul>
 */
public final class Snapshot {
    public final LocalDate today = AppClock.today();
    public final FinanceConfig config;
    public final List<Account> accounts;
    public final List<Category> categories;
    /** Every entry, newest first (completed and planned). */
    public final List<Txn> txns;
    /** Entries dated today or earlier, newest first. */
    public final List<Txn> effective;
    /** Entries dated after today, newest first. */
    public final List<Txn> planned;
    public final List<Holding> holdings;
    public final List<Budget> budgets;
    public final List<RecurringRule> rules;
    public final List<Person> persons;
    public final List<Loan> loans;
    public final List<Valuation> valuations;
    public final Map<Long, Person> personById = new HashMap<>();
    public final Map<Long, Loan> loanById = new HashMap<>();

    public final Map<Long, Account> accountById = new HashMap<>();
    public final Map<Long, Category> categoryById = new HashMap<>();
    public final Map<Long, Holding> holdingById = new HashMap<>();
    public final Map<Long, List<Valuation>> valuationsByHolding = new HashMap<>();
    public final Map<Long, List<Category>> children = new HashMap<>();
    public final Set<Long> salaryCategoryIds = new HashSet<>();
    /** Balances as of today (completed entries only). */
    public final Ledger ledger;
    /** Balances once every planned entry has happened (forecast). */
    public final Ledger projected;
    public final CycleCalculator calc;
    /** False for the light snapshot used by the paged transaction list (no entries loaded). */
    public final boolean full;

    private Snapshot(AppDao dao, FinanceConfig cfg, boolean full) {
        long t0 = Perf.start();
        this.full = full;
        config = cfg;
        Money.setSymbol(cfg.currency);
        accounts = dao.accounts();
        categories = dao.categories();
        holdings = dao.holdings();
        budgets = dao.budgets();
        rules = dao.rules();
        persons = dao.persons();
        loans = dao.loans();
        valuations = full ? dao.valuations() : Collections.<Valuation>emptyList();
        txns = full ? dao.txns() : Collections.<Txn>emptyList();
        effective = new ArrayList<>(txns.size());
        planned = new ArrayList<>();
        for (Txn t : txns) {
            if (t.date.isAfter(today)) planned.add(t);
            else effective.add(t);
        }
        for (Person p : persons) personById.put(p.id, p);
        for (Loan l : loans) loanById.put(l.id, l);
        for (Account a : accounts) accountById.put(a.id, a);
        for (Holding h : holdings) holdingById.put(h.id, h);
        for (Valuation v : valuations) {
            List<Valuation> list = valuationsByHolding.get(v.holdingId);
            if (list == null) {
                list = new ArrayList<>();
                valuationsByHolding.put(v.holdingId, list);
            }
            list.add(v);
        }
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
        ledger = new Ledger(effective);
        projected = new Ledger(txns);
        List<LocalDate> salaryDays = full ? salaryDates(txns, salaryCategoryIds, today)
                : dao.incomeDatesIn(new ArrayList<>(salaryCategoryIds), today);
        calc = new CycleCalculator(cfg.cycleStartDay, cfg.salaryDriven, salaryDays);
        Perf.log(full ? "snapshot" : "snapshot-lite", t0, txns.size() + " entries");
    }

    /** Everything, including all entries (dashboard, analytics, editors). */
    public static Snapshot load(Context c) {
        Repository repo = Repository.of(c);
        return new Snapshot(repo.dao(), repo.config(), true);
    }

    /** Lookups only (accounts, categories, people…), no entries: for the paged transaction list. */
    public static Snapshot loadLookups(Context c) {
        Repository repo = Repository.of(c);
        return new Snapshot(repo.dao(), repo.config(), false);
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

    /**
     * The salary days that decide where cycles start: salary that has actually been RECEIVED,
     * i.e. dated on or before {@code asOf} and not an automatic posting you haven't confirmed yet.
     * A planned (future) salary only affects forecasts: it can't move today's cycle before the
     * money arrives. The same rule is used by every screen, the paged history, the rollover and
     * its repairs, so they always agree on which cycle a day belongs to.
     */
    public static List<LocalDate> salaryDates(List<Txn> txns, Set<Long> salaryCats, LocalDate asOf) {
        List<LocalDate> out = new ArrayList<>();
        for (Txn t : txns) {
            if (isReceivedSalary(t, salaryCats, asOf)) out.add(t.date);
        }
        return out;
    }

    public static boolean isReceivedSalary(Txn t, Set<Long> salaryCats, LocalDate asOf) {
        return t.type == TxType.INCOME && t.categoryId != null && salaryCats.contains(t.categoryId)
                && !t.date.isAfter(asOf) && !t.has(Txn.FLAG_UNVERIFIED);
    }

    // ---- lookups

    /** Accounts you can use for new entries: not archived, not closed. */
    public List<Account> activeAccounts() {
        List<Account> out = new ArrayList<>();
        for (Account a : accounts) if (!a.archived && !a.isClosed()) out.add(a);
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

    // ---- planned entries & reviews

    public boolean isPlanned(Txn t) {
        return t.date.isAfter(today);
    }

    /** Planned entries touching an account. */
    public int plannedCountFor(long accountId) {
        int n = 0;
        for (Txn t : planned) {
            if (t.accountId == accountId || (t.toAccountId != null && t.toAccountId == accountId)) n++;
        }
        return n;
    }

    /** Entries posted automatically by a schedule and not yet confirmed. */
    public List<Txn> unverified() {
        List<Txn> out = new ArrayList<>();
        for (Txn t : txns) if (t.has(Txn.FLAG_UNVERIFIED)) out.add(t);
        return out;
    }

    /** Entries the v0.3 upgrade asked you to look at. */
    public List<Txn> needingReview() {
        List<Txn> out = new ArrayList<>();
        for (Txn t : txns) if ((t.flags & Txn.REVIEW_FLAGS) != 0) out.add(t);
        return out;
    }

    // ---- cycles & budgets

    public Cycle currentCycle() {
        return calc.cycleFor(today);
    }

    /** Completed entries only; planned ones inside the cycle are reported separately. */
    public CycleStats stats(Cycle c) {
        return CycleStats.compute(txns, c, salaryCategoryIds, today);
    }

    public Cycle budgetPeriod(Budget b) {
        if (Budget.PERIOD_CUSTOM.equals(b.period) && b.startDate != null && b.endDate != null
                && !b.endDate.isBefore(b.startDate)) {
            return new Cycle(b.startDate, b.endDate);
        }
        return currentCycle();
    }

    public BudgetProgress progress(Budget b) {
        return BudgetProgress.compute(effective, expand(b.categorySet()), budgetPeriod(b), b.limitAmount, today);
    }

    /** Expenses (completed) by top-level category in a period, largest first. */
    public LinkedHashMap<Category, Long> expenseBreakdown(Cycle period) {
        Map<Long, Long> sums = new HashMap<>();
        long uncategorised = 0;
        for (Txn t : effective) {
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
        /** The valuation the value is based on, or null. */
        public Valuation mark;
        /** Money added (+) / withdrawn (−) after that valuation, included in {@link #value}. */
        public long flowsAfterMark;
        /** The value isn't one you entered for today (see {@link HoldingValue}). */
        public boolean estimate;
        public boolean interestBased;
        /** A carried-over value needs your attention (e.g. it was negative). */
        public boolean needsReview;
        /**
         * R10: the value can't be estimated (withdrawals since the last value exceed it). {@link #value}
         * is 0 and is left out of totals, which then say so; {@link #gain()} is not meaningful.
         */
        public boolean unknown;
        /** R15: unknown because part was withdrawn on this day with what's left unknown; else null. */
        public LocalDate unknownSince;
        public final List<InterestCalculator.Deposit> deposits = new ArrayList<>();

        public long gain() {
            return value + redeemed - invested;
        }

        public double gainPct() {
            return invested <= 0 ? 0 : (gain() * 100.0) / invested;
        }
    }

    public List<Valuation> valuationsOf(long holdingId) {
        List<Valuation> list = valuationsByHolding.get(holdingId);
        return list == null ? Collections.<Valuation>emptyList() : list;
    }

    public HoldingStats holdingStats(Holding h) {
        HoldingStats s = new HoldingStats();
        List<Txn> flows = new ArrayList<>();
        for (Txn t : effective) if (t.holdingId != null && t.holdingId == h.id) flows.add(0, t);
        if (h.openingInvested > 0) {
            s.deposits.add(new InterestCalculator.Deposit(h.startDate != null ? h.startDate : today, h.openingInvested));
        }
        long redeemed = 0;
        for (Txn t : flows) {
            if (t.type == TxType.INVEST) s.deposits.add(new InterestCalculator.Deposit(t.date, t.amount));
            else if (t.type == TxType.REDEEM) redeemed += t.amount;
        }
        if (h.type.hasInterest() && h.rateBp > 0) {
            int times = h.type == HoldingType.PPF ? 1 : 4;
            LocalDate on = (h.maturityDate != null && today.isAfter(h.maturityDate)) ? h.maturityDate : today;
            s.estimated = Math.max(0, InterestCalculator.valueAt(s.deposits, h.rateBp, times, on) - redeemed);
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
        List<HoldingValue.Mark> marks = new ArrayList<>();
        Map<Long, Valuation> byId = new HashMap<>();
        for (Valuation v : valuationsOf(h.id)) {
            marks.add(new HoldingValue.Mark(v.id, v.date, v.value, v.txnId, v.isUnknownMarker(), v.createdAt));
            byId.put(v.id, v);
        }
        HoldingValue.Result r = HoldingValue.compute(h.openingInvested, flows, marks, today, s.estimated);
        s.invested = r.invested;
        s.redeemed = r.redeemed;
        s.value = r.value;
        s.flowsAfterMark = r.flowsAfterMark;
        s.estimate = r.estimate;
        s.interestBased = r.interestBased;
        s.unknown = r.unknown;
        s.unknownSince = r.unknownSince;
        s.mark = r.mark == null ? null : byId.get(r.mark.id);
        s.needsReview = s.mark != null && s.mark.needsReview();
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

    /** As of today: later repayments or top-ups don't count yet. */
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
        return TxnValidator.heldEffect(t);
    }

    /** Money of this person that you hold today, optionally in one account only. */
    public long heldFor(long personId, Long accountId) {
        long sum = 0;
        for (Txn t : effective) {
            if (t.personId == null || t.personId != personId) continue;
            if (accountId != null && t.accountId != accountId) continue;
            sum += heldEffect(t);
        }
        return sum;
    }

    /** Per person, the money held for them in one account today (non-zero only), largest first. */
    public LinkedHashMap<Person, Long> heldInAccount(long accountId) {
        Map<Long, Long> sums = new HashMap<>();
        for (Txn t : effective) {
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

    /** Your own money today: everything in accounts minus what you hold for others. */
    public long ownCash() {
        return ledger.total() - ledger.fundTotal(Fund.HELD);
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
