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
import com.kshitij.accounttracker.domain.AccountType;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.HoldingType;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.domain.TxnValidator;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Serialises the whole database to JSON and back. The JSON is never written to disk in plain
 * form; {@code BackupCrypto} encrypts it first.
 *
 * <p><b>Restore</b> is staged: the file is parsed and the complete history validated in memory
 * ({@link #stage}) before anything is touched, and problems are reported specifically. Fixable
 * issues from older versions (e.g. a negative investment value) are listed for review instead of
 * rejected, and are restored as recorded, never replaced. Then {@link #apply} replaces every
 * table AND the financial settings in one transaction.
 *
 * <p><b>Export</b> reads everything in one transaction (a consistent snapshot); callers verify
 * the encrypted file by decrypting and staging it again ({@link #verifyRoundTrip}) before keeping it.
 */
public final class BackupManager {
    /** v3 adds valuations, rollover start, account.closedOn, txn occurrence/cycle/flags. v1–v2 still restore. */
    /** 4 adds txn.daySeq (R17). Older apps refuse a newer format instead of losing the order. */
    public static final int FORMAT = 4;
    private static final long MAX_ABS_AMOUNT = TxnValidator.MAX_ABS_AMOUNT;
    // The same limits the app enforces when you type (TxnValidator): nothing is ever shortened here.
    private static final int MAX_TEXT = TxnValidator.MAX_NOTE;
    private static final int MAX_NAME = TxnValidator.MAX_NAME;
    private static final int MAX_EMOJI = TxnValidator.MAX_EMOJI;

    private BackupManager() {}

    /** Counts and checksums, to prove a backup holds exactly what was exported. */
    public static final class Summary {
        public int accounts, categories, holdings, budgets, rules, txns, persons, loans, valuations;
        public long txnAmountSum, valuationSum;

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Summary)) return false;
            Summary s = (Summary) o;
            return accounts == s.accounts && categories == s.categories && holdings == s.holdings && budgets == s.budgets
                    && rules == s.rules && txns == s.txns && persons == s.persons && loans == s.loans
                    && valuations == s.valuations && txnAmountSum == s.txnAmountSum && valuationSum == s.valuationSum;
        }

        @Override
        public int hashCode() {
            return (int) (txns * 31L + txnAmountSum);
        }

        @Override
        public String toString() {
            return txns + " entries, " + accounts + " accounts, " + holdings + " investments, " + rules + " schedules, "
                    + persons + " people, " + loans + " loans";
        }
    }

    // ------------------------------------------------------------------ export

    public static final class Export {
        public final String json;
        public final Summary summary;
        final long exportedAt;

        Export(String json, Summary summary, long exportedAt) {
            this.json = json;
            this.summary = summary;
            this.exportedAt = exportedAt;
        }
    }

    /** The whole database, read in one transaction so the copy is consistent. */
    public static Export export(Context c) {
        Repository repo = Repository.of(c);
        AppDatabase db = repo.db();
        return db.runInTransaction(() -> {
            AppDao dao = db.dao();
            Parsed p = new Parsed();
            p.config = repo.config();
            p.accounts.addAll(dao.accounts());
            p.categories.addAll(dao.categories());
            p.holdings.addAll(dao.holdings());
            p.valuations.addAll(dao.valuations());
            p.budgets.addAll(dao.budgets());
            p.rules.addAll(dao.rules());
            p.txns.addAll(dao.txns());
            p.persons.addAll(dao.persons());
            p.loans.addAll(dao.loans());
            long at = AppClock.nowMillis();
            try {
                return new Export(toJson(p, at), summarize(p), at);
            } catch (JSONException e) {
                throw new IllegalStateException("Couldn't build the backup: " + e.getMessage(), e);
            }
        });
    }

    /**
     * The one JSON writer, used both to export and to re-write a staged backup for the
     * field-by-field verification ({@link #verifyRoundTrip}).
     */
    private static String toJson(Parsed p, long exportedAt) throws JSONException {
        FinanceConfig cfg = p.config;
        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("app", "AccountTracker");
        root.put("exportedAt", exportedAt);

        JSONObject settings = new JSONObject();
        settings.put("cycleStartDay", cfg.cycleStartDay);
        settings.put("earlySalary", cfg.salaryDriven);
        settings.put("rollover", cfg.rollover);
        settings.put("currency", cfg.currency);
        settings.put("lastClosedEnd", day(cfg.lastClosedEnd));
        settings.put("rolloverFrom", day(cfg.rolloverFrom));
        settings.put("pendingRepairFrom", day(cfg.pendingRepairFrom));
        root.put("settings", settings);

        JSONArray arr = new JSONArray();
        for (Account a : p.accounts) {
            JSONObject o = new JSONObject();
            o.put("id", a.id);
            o.put("name", a.name);
            o.put("type", a.type.name());
            o.put("emoji", a.emoji);
            o.put("color", a.color);
            o.put("archived", a.archived);
            o.put("sortOrder", a.sortOrder);
            o.put("note", a.note);
            o.put("createdAt", a.createdAt);
            o.put("closedOn", day(a.closedOn));
            arr.put(o);
        }
        root.put("accounts", arr);

        arr = new JSONArray();
        for (Category k : p.categories) {
            JSONObject o = new JSONObject();
            o.put("id", k.id);
            o.put("name", k.name);
            o.put("kind", k.kind.name());
            o.put("parentId", k.parentId);
            o.put("emoji", k.emoji);
            o.put("color", k.color);
            o.put("isSalary", k.isSalary);
            o.put("archived", k.archived);
            o.put("sortOrder", k.sortOrder);
            arr.put(o);
        }
        root.put("categories", arr);

        arr = new JSONArray();
        for (Holding h : p.holdings) {
            JSONObject o = new JSONObject();
            o.put("id", h.id);
            o.put("name", h.name);
            o.put("type", h.type.name());
            o.put("institution", h.institution);
            o.put("accountId", h.accountId);
            o.put("openingInvested", h.openingInvested);
            // The v0.2 value, kept unchanged for the record; the valuations below are what counts.
            o.put("currentValue", h.currentValue);
            o.put("valueUpdated", day(h.valueUpdated));
            o.put("rateBp", h.rateBp);
            o.put("startDate", day(h.startDate));
            o.put("maturityDate", day(h.maturityDate));
            o.put("closed", h.closed);
            o.put("note", h.note);
            o.put("color", h.color);
            arr.put(o);
        }
        root.put("holdings", arr);

        arr = new JSONArray();
        for (Valuation v : p.valuations) {
            JSONObject o = new JSONObject();
            o.put("id", v.id);
            o.put("holdingId", v.holdingId);
            o.put("date", v.date.toEpochDay());
            o.put("value", v.value);
            o.put("unknownDate", v.unknownDate);
            o.put("flags", v.flags);
            o.put("note", v.note);
            o.put("createdAt", v.createdAt);
            o.put("txnId", v.txnId == null ? JSONObject.NULL : v.txnId);
            arr.put(o);
        }
        root.put("valuations", arr);

        arr = new JSONArray();
        for (Budget b : p.budgets) {
            JSONObject o = new JSONObject();
            o.put("id", b.id);
            o.put("name", b.name);
            o.put("limitAmount", b.limitAmount);
            o.put("period", b.period);
            o.put("startDate", day(b.startDate));
            o.put("endDate", day(b.endDate));
            o.put("categoryIds", b.categoryIds);
            o.put("emoji", b.emoji);
            o.put("color", b.color);
            o.put("createdAt", b.createdAt);
            arr.put(o);
        }
        root.put("budgets", arr);

        arr = new JSONArray();
        for (RecurringRule r : p.rules) {
            JSONObject o = new JSONObject();
            o.put("id", r.id);
            o.put("name", r.name);
            o.put("kind", r.kind.name());
            o.put("amount", r.amount);
            o.put("accountId", r.accountId);
            o.put("fund", r.fund.name());
            o.put("toAccountId", r.toAccountId);
            o.put("toFund", r.toFund == null ? null : r.toFund.name());
            o.put("categoryId", r.categoryId);
            o.put("holdingId", r.holdingId);
            o.put("freq", r.freq.name());
            o.put("anchorDay", r.anchorDay);
            o.put("startDate", r.startDate.toEpochDay());
            o.put("nextDue", r.nextDue.toEpochDay());
            o.put("endDate", day(r.endDate));
            o.put("remaining", r.remaining);
            o.put("autoPost", r.autoPost);
            o.put("active", r.active);
            o.put("note", r.note);
            o.put("promptedFor", day(r.promptedFor));
            o.put("revision", r.revision);
            arr.put(o);
        }
        root.put("recurring", arr);

        arr = new JSONArray();
        for (Txn t : p.txns) {
            JSONObject o = new JSONObject();
            o.put("id", t.id);
            o.put("type", t.type.name());
            o.put("amount", t.amount);
            o.put("date", t.date.toEpochDay());
            o.put("accountId", t.accountId);
            o.put("fund", t.fund.name());
            o.put("toAccountId", t.toAccountId);
            o.put("toFund", t.toFund == null ? null : t.toFund.name());
            o.put("categoryId", t.categoryId);
            o.put("holdingId", t.holdingId);
            o.put("note", t.note);
            o.put("recurringId", t.recurringId);
            o.put("system", t.system);
            o.put("createdAt", t.createdAt);
            o.put("personId", t.personId);
            o.put("loanId", t.loanId);
            o.put("occurrenceDate", day(t.occurrenceDate));
            o.put("cycleEnd", day(t.cycleEnd));
            o.put("flags", t.flags);
            o.put("daySeq", t.daySeq);
            arr.put(o);
        }
        root.put("txns", arr);

        arr = new JSONArray();
        for (Person pr : p.persons) {
            JSONObject o = new JSONObject();
            o.put("id", pr.id);
            o.put("name", pr.name);
            o.put("emoji", pr.emoji);
            o.put("note", pr.note);
            o.put("archived", pr.archived);
            o.put("createdAt", pr.createdAt);
            arr.put(o);
        }
        root.put("persons", arr);

        arr = new JSONArray();
        for (Loan l : p.loans) {
            JSONObject o = new JSONObject();
            o.put("id", l.id);
            o.put("personId", l.personId);
            o.put("title", l.title);
            o.put("openingPrincipal", l.openingPrincipal);
            o.put("interestType", l.interestType);
            o.put("rateBp", l.rateBp);
            o.put("ratePerMonth", l.ratePerMonth);
            o.put("fixedInterest", l.fixedInterest);
            o.put("startDate", day(l.startDate));
            o.put("dueDate", day(l.dueDate));
            o.put("closed", l.closed);
            o.put("note", l.note);
            o.put("createdAt", l.createdAt);
            arr.put(o);
        }
        root.put("loans", arr);
        return root.toString();
    }

    private static Object day(LocalDate d) {
        return d == null ? JSONObject.NULL : d.toEpochDay();
    }

    // ------------------------------------------------------------------ restore: stage

    /** A parsed and validated backup, not yet applied. */
    public static final class Staged {
        final Parsed p;
        public final int format;
        public final Summary summary;
        /** Issues that don't block a restore but that you should look at afterwards. */
        public final List<String> review = new ArrayList<>();

        Staged(Parsed p, int format, Summary summary) {
            this.p = p;
            this.format = format;
            this.summary = summary;
        }

        public boolean needsReview() {
            return !review.isEmpty();
        }
    }

    static final class Parsed {
        final List<Account> accounts = new ArrayList<>();
        final List<Category> categories = new ArrayList<>();
        final List<Holding> holdings = new ArrayList<>();
        final List<Budget> budgets = new ArrayList<>();
        final List<RecurringRule> rules = new ArrayList<>();
        final List<Txn> txns = new ArrayList<>();
        final List<Person> persons = new ArrayList<>();
        final List<Loan> loans = new ArrayList<>();
        final List<Valuation> valuations = new ArrayList<>();
        FinanceConfig config = new FinanceConfig();
    }

    /**
     * Parses and validates a decrypted backup completely, in memory. Nothing is written.
     *
     * @throws IllegalArgumentException with a specific, readable reason
     */
    public static Staged stage(String json) {
        Parsed p;
        int format;
        try {
            JSONObject root = new JSONObject(json);
            if (!"AccountTracker".equals(root.optString("app"))) {
                throw new IllegalArgumentException("This file isn't an Account Tracker backup.");
            }
            format = root.getInt("format");
            if (format > FORMAT) {
                throw new IllegalArgumentException("This backup was made by a newer version of the app (format " + format
                        + "). Update the app first.");
            }
            p = parse(root, format);
        } catch (JSONException e) {
            throw new IllegalArgumentException("The backup file is damaged (" + e.getMessage() + ").", e);
        }
        List<String> review = new ArrayList<>();
        if (format < 3) {
            // Same one-time upgrade as the database gets: values become valuations, old rollovers
            // are linked, future-dated entries are flagged. No amount changes.
            List<Valuation> carried = new ArrayList<>();
            DataUpgrade.Report rep = DataUpgrade.upgradeRows(p.txns, p.rules, p.holdings, new HashSet<>(),
                    p.categories, p.config, AppClock.today(), carried);
            long next = 1;
            for (Valuation v : carried) v.id = next++;
            p.valuations.addAll(carried);
            review.addAll(rep.review);
            if (rep.flaggedFuture > 0) {
                review.add(rep.flaggedFuture + " entries are dated after today. They count only from their date and "
                        + "are marked for review.");
            }
        }
        // R17/R18: before/after answers from schema-4 test builds become explicit same-day positions,
        // marked for review (no-op for anything this version exported).
        int orders = DataUpgrade.convertLegacyOrder(p.txns, p.valuations);
        if (orders > 0) {
            review.add(orders + " investment day(s) had an older before/after answer. They were turned into an explicit "
                    + "order and marked for review: check the order of that day's entries.");
        }
        validate(p, review);
        Staged out = new Staged(p, format, summarize(p));
        out.review.addAll(review);
        return out;
    }

    static Summary summarize(Parsed p) {
        Summary s = new Summary();
        s.accounts = p.accounts.size();
        s.categories = p.categories.size();
        s.holdings = p.holdings.size();
        s.budgets = p.budgets.size();
        s.rules = p.rules.size();
        s.txns = p.txns.size();
        s.persons = p.persons.size();
        s.loans = p.loans.size();
        s.valuations = p.valuations.size();
        for (Txn t : p.txns) s.txnAmountSum += t.amount;
        for (Valuation v : p.valuations) s.valuationSum += v.value;
        return s;
    }

    private static String describe(Txn t) {
        return "Entry " + t.id + " (" + t.type.label + ", dated " + t.date + ")";
    }

    /** Checks the complete staged history. Fatal problems throw; fixable ones go to {@code review}. */
    private static void validate(Parsed p, List<String> review) {
        Map<Long, Account> accounts = new HashMap<>();
        for (Account a : p.accounts) if (accounts.put(a.id, a) != null) throw dup("account", a.id);
        Set<Long> categories = new HashSet<>();
        for (Category k : p.categories) if (!categories.add(k.id)) throw dup("category", k.id);
        Map<Long, Person> persons = new HashMap<>();
        for (Person pr : p.persons) if (persons.put(pr.id, pr) != null) throw dup("person", pr.id);
        Map<Long, Loan> loans = new HashMap<>();
        for (Loan l : p.loans) {
            if (loans.put(l.id, l) != null) throw dup("loan", l.id);
            if (!persons.containsKey(l.personId)) {
                throw new IllegalArgumentException("Loan " + l.id + " belongs to a person who isn't in the backup.");
            }
        }
        Set<Long> holdings = new HashSet<>();
        for (Holding h : p.holdings) {
            if (!holdings.add(h.id)) throw dup("investment", h.id);
            if (h.accountId != null && !accounts.containsKey(h.accountId)) h.accountId = null; // a default only
        }
        Set<Long> budgets = new HashSet<>();
        for (Budget b : p.budgets) if (!budgets.add(b.id)) throw dup("budget", b.id);
        Set<Long> valuations = new HashSet<>();
        for (Valuation v : p.valuations) {
            if (!valuations.add(v.id)) throw dup("valuation", v.id);
            if (!holdings.contains(v.holdingId)) {
                throw new IllegalArgumentException("Valuation " + v.id + " belongs to an investment that isn't in the backup.");
            }
            if (v.value < 0 && (v.flags & Valuation.FLAG_NEEDS_REVIEW) == 0) {
                v.flags |= Valuation.FLAG_NEEDS_REVIEW;
                review.add("An investment value of " + Money.formatRaw(v.value) + " (" + v.date + ") is negative. It is "
                        + "kept as recorded and marked for review.");
            }
        }
        Set<Long> rules = new HashSet<>();
        for (RecurringRule r : p.rules) {
            if (!rules.add(r.id)) throw dup("schedule", r.id);
            if (!accounts.containsKey(r.accountId)) {
                throw new IllegalArgumentException("Schedule \"" + r.name + "\" uses an account that isn't in the backup.");
            }
            if (r.kind == TxType.TRANSFER && (r.toAccountId == null || !accounts.containsKey(r.toAccountId))) {
                throw new IllegalArgumentException("Schedule \"" + r.name + "\" transfers to an account that isn't in the backup.");
            }
        }

        TxnValidator.Refs refs = new TxnValidator.Refs() {
            @Override
            public boolean accountExists(long id) {
                return accounts.containsKey(id);
            }

            @Override
            public LocalDate accountClosedOn(long id) {
                Account a = accounts.get(id);
                return a == null ? null : a.closedOn;
            }

            @Override
            public boolean personExists(long id) {
                return persons.containsKey(id);
            }

            @Override
            public Long loanPerson(long loanId) {
                Loan l = loans.get(loanId);
                return l == null ? null : l.personId;
            }

            @Override
            public boolean holdingExists(long id) {
                return holdings.contains(id);
            }

            @Override
            public String accountName(long id) {
                Account a = accounts.get(id);
                return a == null ? "a missing account" : a.name;
            }

            @Override
            public String personName(long id) {
                Person pr = persons.get(id);
                return pr == null ? "a missing person" : pr.name;
            }
        };

        Set<Long> ids = new HashSet<>();
        Set<String> occurrences = new HashSet<>();
        int unlinked = 0;
        for (Txn t : p.txns) {
            if (!ids.add(t.id)) throw dup("entry", t.id);
            try {
                TxnValidator.checkShape(null, t, refs, true);
            } catch (TxnValidator.Problem e) {
                throw new IllegalArgumentException(describe(t) + ": " + e.getMessage(), e);
            }
            if (t.recurringId != null && t.occurrenceDate != null
                    && !occurrences.add(t.recurringId + ":" + t.occurrenceDate)) {
                t.occurrenceDate = null; // keep the entry; it just isn't linked to that due date
                unlinked++;
            }
        }
        if (unlinked > 0) {
            review.add(unlinked + " schedule entries shared a due date with another and were unlinked from it (amounts unchanged).");
        }
        // A value entered with a withdrawal (R10) must point at that withdrawal.
        Set<Long> withdrawals = new HashSet<>();
        for (Txn t : p.txns) if (t.type == TxType.REDEEM && t.holdingId != null) withdrawals.add(t.id);
        int valueLinks = 0;
        for (Valuation v : p.valuations) {
            if (v.txnId != null && !withdrawals.contains(v.txnId)) {
                v.txnId = null;
                valueLinks++;
            }
        }
        if (valueLinks > 0) {
            review.add(valueLinks + " investment value(s) were linked to a withdrawal that isn't in the backup. "
                    + "The values were kept as entered, no longer linked.");
        }
        // Others' money: order-independent totals per (person, account), so the order rows appear
        // in the file can never cause a false rejection.
        for (Map.Entry<String, Long> e : TxnValidator.negativeHeld(p.txns).entrySet()) {
            String[] parts = e.getKey().split(":");
            long pid = Long.parseLong(parts[0]);
            long aid = Long.parseLong(parts[1]);
            review.add(refs.personName(pid) + "'s money in " + refs.accountName(aid) + " totals " + Money.formatRaw(e.getValue())
                    + " (more was paid out than received). Correct their entries after restoring.");
        }
    }

    private static IllegalArgumentException dup(String what, long id) {
        return new IllegalArgumentException("The backup lists " + what + " " + id + " twice.");
    }

    private static Parsed parse(JSONObject root, int format) throws JSONException {
        Parsed p = new Parsed();

        JSONObject s = root.getJSONObject("settings");
        FinanceConfig cfg = p.config;
        cfg.cycleStartDay = Math.max(1, Math.min(28, s.getInt("cycleStartDay")));
        cfg.salaryDriven = s.optBoolean("earlySalary", true);
        cfg.rollover = FinanceConfig.ROLLOVER_CARRY.equals(s.optString("rollover"))
                ? FinanceConfig.ROLLOVER_CARRY : FinanceConfig.ROLLOVER_SAVINGS;
        cfg.currency = text(s.optString("currency", "₹"), 4);
        if (cfg.currency.trim().isEmpty()) cfg.currency = "₹";
        cfg.lastClosedEnd = optDate(s, "lastClosedEnd");
        cfg.rolloverFrom = optDate(s, "rolloverFrom");
        cfg.pendingRepairFrom = optDate(s, "pendingRepairFrom");

        JSONArray arr = root.getJSONArray("accounts");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Account a = new Account();
            a.id = o.getLong("id");
            a.name = text(o.getString("name"), MAX_NAME);
            a.type = AccountType.valueOf(o.getString("type"));
            a.emoji = optText(o, "emoji", MAX_EMOJI);
            a.color = o.optInt("color");
            a.archived = o.optBoolean("archived");
            a.sortOrder = o.optInt("sortOrder");
            a.note = optText(o, "note", MAX_TEXT);
            a.createdAt = o.optLong("createdAt");
            a.closedOn = optDate(o, "closedOn");
            p.accounts.add(a);
        }
        arr = root.getJSONArray("categories");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Category k = new Category();
            k.id = o.getLong("id");
            k.name = text(o.getString("name"), MAX_NAME);
            k.kind = TxType.valueOf(o.getString("kind"));
            k.parentId = optLong(o, "parentId");
            k.emoji = optText(o, "emoji", MAX_EMOJI);
            k.color = o.optInt("color");
            k.isSalary = o.optBoolean("isSalary");
            k.archived = o.optBoolean("archived");
            k.sortOrder = o.optInt("sortOrder");
            p.categories.add(k);
        }
        arr = root.getJSONArray("holdings");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Holding h = new Holding();
            h.id = o.getLong("id");
            h.name = text(o.getString("name"), MAX_NAME);
            h.type = HoldingType.valueOf(o.getString("type"));
            h.institution = optText(o, "institution", MAX_NAME);
            h.accountId = optLong(o, "accountId");
            h.openingInvested = amount(o.optLong("openingInvested"), "Investment " + h.id + " (invested before the app)");
            // Signed: v0.2 could store a negative running value. It is kept as recorded and,
            // for older backups, turned into a valuation marked for review.
            h.currentValue = signedAmountOrNull(optLong(o, "currentValue"), "Investment " + h.id + " (current value)");
            h.valueUpdated = optDate(o, "valueUpdated");
            h.rateBp = Math.max(0, Math.min(10_000, o.optInt("rateBp")));
            h.startDate = optDate(o, "startDate");
            h.maturityDate = optDate(o, "maturityDate");
            h.closed = o.optBoolean("closed");
            h.note = optText(o, "note", MAX_TEXT);
            h.color = o.optInt("color");
            p.holdings.add(h);
        }
        JSONArray vals = root.optJSONArray("valuations");
        if (vals != null) {
            for (int i = 0; i < vals.length(); i++) {
                JSONObject o = vals.getJSONObject(i);
                Valuation v = new Valuation();
                v.id = o.getLong("id");
                v.holdingId = o.getLong("holdingId");
                v.date = LocalDate.ofEpochDay(o.getLong("date"));
                v.value = signedAmount(o.getLong("value"), "Valuation " + v.id);
                v.unknownDate = o.optBoolean("unknownDate");
                v.flags = o.optInt("flags");
                v.note = optText(o, "note", MAX_TEXT);
                v.createdAt = o.optLong("createdAt");
                v.txnId = optLong(o, "txnId");
                p.valuations.add(v);
            }
        }
        arr = root.getJSONArray("budgets");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Budget b = new Budget();
            b.id = o.getLong("id");
            b.name = text(o.getString("name"), MAX_NAME);
            b.limitAmount = amount(o.getLong("limitAmount"), "Budget " + b.id);
            b.period = Budget.PERIOD_CUSTOM.equals(o.optString("period")) ? Budget.PERIOD_CUSTOM : Budget.PERIOD_CYCLE;
            b.startDate = optDate(o, "startDate");
            b.endDate = optDate(o, "endDate");
            String ids = o.optString("categoryIds", "");
            if (!ids.matches("[0-9,]*")) throw new IllegalArgumentException("Budget " + b.id + " has an invalid category list.");
            b.categoryIds = ids;
            b.emoji = optText(o, "emoji", MAX_EMOJI);
            b.color = o.optInt("color");
            b.createdAt = o.optLong("createdAt");
            p.budgets.add(b);
        }
        arr = root.getJSONArray("recurring");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            RecurringRule r = new RecurringRule();
            r.id = o.getLong("id");
            r.name = text(o.getString("name"), MAX_NAME);
            r.kind = TxType.valueOf(o.getString("kind"));
            r.amount = amount(o.getLong("amount"), "Schedule " + r.id);
            r.accountId = o.getLong("accountId");
            r.fund = Fund.valueOf(o.getString("fund"));
            r.toAccountId = optLong(o, "toAccountId");
            r.toFund = o.isNull("toFund") || !o.has("toFund") ? null : Fund.valueOf(o.getString("toFund"));
            r.categoryId = optLong(o, "categoryId");
            r.holdingId = optLong(o, "holdingId");
            r.freq = Freq.valueOf(o.getString("freq"));
            r.anchorDay = Math.max(1, Math.min(31, o.getInt("anchorDay")));
            r.startDate = LocalDate.ofEpochDay(o.getLong("startDate"));
            r.nextDue = LocalDate.ofEpochDay(o.getLong("nextDue"));
            r.endDate = optDate(o, "endDate");
            r.remaining = o.isNull("remaining") || !o.has("remaining") ? null : o.getInt("remaining");
            r.autoPost = o.optBoolean("autoPost", true);
            r.active = o.optBoolean("active", true);
            r.note = optText(o, "note", MAX_TEXT);
            r.promptedFor = optDate(o, "promptedFor");
            r.revision = Math.max(0, o.optLong("revision"));
            p.rules.add(r);
        }
        arr = root.getJSONArray("txns");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Txn t = new Txn();
            t.id = o.getLong("id");
            t.type = TxType.valueOf(o.getString("type"));
            t.amount = o.getLong("amount");
            t.date = LocalDate.ofEpochDay(o.getLong("date"));
            t.accountId = o.getLong("accountId");
            t.fund = Fund.valueOf(o.getString("fund"));
            t.toAccountId = optLong(o, "toAccountId");
            t.toFund = o.isNull("toFund") || !o.has("toFund") ? null : Fund.valueOf(o.getString("toFund"));
            t.categoryId = optLong(o, "categoryId");
            t.holdingId = optLong(o, "holdingId");
            t.note = optText(o, "note", MAX_TEXT);
            t.recurringId = optLong(o, "recurringId");
            t.system = o.optBoolean("system");
            t.createdAt = o.optLong("createdAt");
            t.personId = optLong(o, "personId");
            t.loanId = optLong(o, "loanId");
            if (format >= 3) {
                t.occurrenceDate = optDate(o, "occurrenceDate");
                t.cycleEnd = optDate(o, "cycleEnd");
                t.flags = o.optInt("flags");
                t.daySeq = Math.max(0, o.optLong("daySeq"));
            }
            p.txns.add(t);
        }
        JSONArray people = root.optJSONArray("persons");
        if (people != null) {
            for (int i = 0; i < people.length(); i++) {
                JSONObject o = people.getJSONObject(i);
                Person pr = new Person();
                pr.id = o.getLong("id");
                pr.name = text(o.getString("name"), MAX_NAME);
                pr.emoji = optText(o, "emoji", MAX_EMOJI);
                pr.note = optText(o, "note", MAX_TEXT);
                pr.archived = o.optBoolean("archived");
                pr.createdAt = o.optLong("createdAt");
                p.persons.add(pr);
            }
        }
        JSONArray ls = root.optJSONArray("loans");
        if (ls != null) {
            for (int i = 0; i < ls.length(); i++) {
                JSONObject o = ls.getJSONObject(i);
                Loan l = new Loan();
                l.id = o.getLong("id");
                l.personId = o.getLong("personId");
                l.title = text(o.optString("title", ""), MAX_NAME);
                l.openingPrincipal = amount(o.optLong("openingPrincipal"), "Loan " + l.id);
                String it = o.optString("interestType", Loan.INTEREST_NONE);
                if (!it.equals(Loan.INTEREST_NONE) && !it.equals(Loan.INTEREST_SIMPLE) && !it.equals(Loan.INTEREST_FIXED)) {
                    throw new IllegalArgumentException("Loan " + l.id + " has an unknown interest type.");
                }
                l.interestType = it;
                l.rateBp = Math.max(0, Math.min(1_000_000, o.optInt("rateBp")));
                l.ratePerMonth = o.optBoolean("ratePerMonth");
                l.fixedInterest = amount(o.optLong("fixedInterest"), "Loan " + l.id);
                l.startDate = optDate(o, "startDate");
                l.dueDate = optDate(o, "dueDate");
                l.closed = o.optBoolean("closed");
                l.note = optText(o, "note", MAX_TEXT);
                l.createdAt = o.optLong("createdAt");
                p.loans.add(l);
            }
        }
        return p;
    }

    // ------------------------------------------------------------------ restore: apply

    /**
     * Replaces everything, entries AND financial settings, in one transaction: afterwards the app
     * holds either the complete old state or the complete restored state, never a mix.
     */
    public static void apply(Context c, Staged s) {
        Repository repo = Repository.of(c);
        AppDatabase db = repo.db();
        AppDao dao = db.dao();
        Parsed p = s.p;
        FinanceConfig cfg = db.runInTransaction(() -> {
            FinanceConfig current = repo.config();
            dao.clearTxns();
            dao.clearRules();
            dao.clearBudgets();
            dao.clearValuations();
            dao.clearHoldings();
            dao.clearAccounts();
            dao.clearCategories();
            dao.clearLoans();
            dao.clearPersons();
            dao.insertAccounts(p.accounts);
            dao.insertPersons(p.persons);
            dao.insertLoans(p.loans);
            dao.insertCategories(p.categories);
            dao.insertHoldings(p.holdings);
            dao.insertValuations(p.valuations);
            dao.insertBudgets(p.budgets);
            dao.insertRules(p.rules);
            dao.insertTxns(p.txns);
            FinanceConfig restored = p.config.copy();
            restored.id = FinanceConfig.ID;
            restored.dataVersion = DataUpgrade.CURRENT;
            restored.revision = current.revision + 1;
            restored.updatedAt = AppClock.nowMillis();
            dao.putConfig(restored);
            repo.audit("restore", "ok", "backup format " + s.format
                    + (s.needsReview() ? ", " + s.review.size() + " item(s) to review" : ""));
            return restored;
        });
        Money.setSymbol(cfg.currency);
        Settings.of(c).mirror(cfg);
    }

    /**
     * Proves an exported file restores to EXACTLY what was exported: the decrypted file is staged
     * with the restore parser and validator, the staged records are written back out with the
     * same writer, and the result must equal the exported text character for character. Every
     * field is compared (text, dates, links, flags, settings), not just counts and totals.
     *
     * @throws IllegalStateException with the reason if it doesn't match
     */
    public static void verifyRoundTrip(String decryptedJson, Export expected) {
        Staged st;
        try {
            st = stage(decryptedJson);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("The backup couldn't be read back: " + e.getMessage(), e);
        }
        if (st.format != FORMAT) throw new IllegalStateException("The backup was written in an unexpected format.");
        String again;
        try {
            again = toJson(st.p, expected.exportedAt);
        } catch (JSONException e) {
            throw new IllegalStateException("The backup couldn't be checked: " + e.getMessage(), e);
        }
        if (!again.equals(expected.json) || !st.summary.equals(expected.summary)) {
            int at = 0;
            int n = Math.min(again.length(), expected.json.length());
            while (at < n && again.charAt(at) == expected.json.charAt(at)) at++;
            throw new IllegalStateException("The backup doesn't restore to exactly your data (first difference in the "
                    + section(expected.json, at) + " section). Nothing was saved.");
        }
    }

    /** Which top-level array a character offset falls in, for a useful error. */
    private static String section(String json, int offset) {
        String[] keys = {"\"settings\"", "\"accounts\"", "\"categories\"", "\"holdings\"", "\"valuations\"", "\"budgets\"",
                "\"recurring\"", "\"txns\"", "\"persons\"", "\"loans\""};
        String found = "header";
        int best = -1;
        for (String k : keys) {
            int i = json.indexOf(k);
            if (i >= 0 && i <= offset && i > best) {
                best = i;
                found = k.replace("\"", "");
            }
        }
        return found;
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Text is never shortened: a value longer than the app allows is refused with a reason (the
     * same limits apply when typing, see {@link TxnValidator}), so a verified backup can't lose text.
     */
    private static String text(String s, int max) {
        if (s == null) return "";
        if (s.length() > max) {
            String start = s.substring(0, Math.min(30, s.length()));
            throw new IllegalArgumentException("A text in the backup is longer than " + max + " characters (it starts \""
                    + start + "…\"). Shorten it in the app, then back up again.");
        }
        return s;
    }

    private static String optText(JSONObject o, String k, int max) {
        if (!o.has(k) || o.isNull(k)) return null;
        return text(o.optString(k), max);
    }

    private static Long optLong(JSONObject o, String k) throws JSONException {
        if (!o.has(k) || o.isNull(k)) return null;
        return o.getLong(k);
    }

    private static LocalDate optDate(JSONObject o, String k) throws JSONException {
        Long v = optLong(o, k);
        return v == null ? null : LocalDate.ofEpochDay(v);
    }

    private static long amount(long v, String what) {
        if (v < 0 || v > MAX_ABS_AMOUNT) throw new IllegalArgumentException(what + " has an invalid amount.");
        return v;
    }

    private static long signedAmount(long v, String what) {
        if (v == Long.MIN_VALUE || Math.abs(v) > MAX_ABS_AMOUNT) throw new IllegalArgumentException(what + " has an invalid amount.");
        return v;
    }

    private static Long signedAmountOrNull(Long v, String what) {
        return v == null ? null : signedAmount(v, what);
    }
}
