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
import com.kshitij.accounttracker.domain.AccountType;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.HoldingType;
import com.kshitij.accounttracker.domain.TxType;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Serialises the whole database to JSON and back. The JSON is never written to disk in plain
 * form; {@code BackupCrypto} encrypts it first. Restore parses and validates everything before
 * touching the database, then replaces all tables in a single transaction.
 */
public final class BackupManager {
    /** v2 adds people, loans, txn.personId/loanId, recurring.promptedFor. v1 files still restore. */
    public static final int FORMAT = 2;
    private static final long MAX_ABS_AMOUNT = 1_000_000_000_000_000L;
    private static final int MAX_TEXT = 1000;

    private BackupManager() {}

    // ------------------------------------------------------------------ export

    public static String exportJson(Context c) throws JSONException {
        AppDao dao = AppDatabase.get(c).dao();
        Settings s = Settings.of(c);
        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("app", "AccountTracker");
        root.put("exportedAt", System.currentTimeMillis());

        JSONObject settings = new JSONObject();
        settings.put("cycleStartDay", s.cycleStartDay());
        settings.put("earlySalary", s.earlySalary());
        settings.put("rollover", s.rollover());
        settings.put("currency", s.currency());
        LocalDate lc = s.lastClosedEnd();
        if (lc != null) settings.put("lastClosedEnd", lc.toEpochDay());
        root.put("settings", settings);

        JSONArray arr = new JSONArray();
        for (Account a : dao.accounts()) {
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
            arr.put(o);
        }
        root.put("accounts", arr);

        arr = new JSONArray();
        for (Category k : dao.categories()) {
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
        for (Holding h : dao.holdings()) {
            JSONObject o = new JSONObject();
            o.put("id", h.id);
            o.put("name", h.name);
            o.put("type", h.type.name());
            o.put("institution", h.institution);
            o.put("accountId", h.accountId);
            o.put("openingInvested", h.openingInvested);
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
        for (Budget b : dao.budgets()) {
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
        for (RecurringRule r : dao.rules()) {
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
            arr.put(o);
        }
        root.put("recurring", arr);

        arr = new JSONArray();
        for (Txn t : dao.txns()) {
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
            arr.put(o);
        }
        root.put("txns", arr);

        arr = new JSONArray();
        for (Person pr : dao.persons()) {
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
        for (Loan l : dao.loans()) {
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

    // ------------------------------------------------------------------ restore

    /** @throws IllegalArgumentException with a readable message if the content is invalid */
    public static void restoreJson(Context c, String json) {
        Parsed p;
        try {
            p = parse(json);
        } catch (JSONException | IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("The backup file is damaged or not from this app.", e);
        }
        AppDatabase db = AppDatabase.get(c);
        AppDao dao = db.dao();
        db.runInTransaction(() -> {
            dao.clearTxns();
            dao.clearRules();
            dao.clearBudgets();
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
            dao.insertBudgets(p.budgets);
            dao.insertRules(p.rules);
            dao.insertTxns(p.txns);
        });
        Settings s = Settings.of(c);
        s.setCycleStartDay(p.cycleStartDay);
        s.setEarlySalary(p.earlySalary);
        s.setRollover(p.rollover);
        s.setCurrency(p.currency);
        s.setLastClosedEnd(p.lastClosedEnd);
    }

    private static final class Parsed {
        final List<Account> accounts = new ArrayList<>();
        final List<Category> categories = new ArrayList<>();
        final List<Holding> holdings = new ArrayList<>();
        final List<Budget> budgets = new ArrayList<>();
        final List<RecurringRule> rules = new ArrayList<>();
        final List<Txn> txns = new ArrayList<>();
        final List<Person> persons = new ArrayList<>();
        final List<Loan> loans = new ArrayList<>();
        int cycleStartDay = 1;
        boolean earlySalary = true;
        String rollover = Settings.ROLLOVER_SAVINGS;
        String currency = "₹";
        LocalDate lastClosedEnd;
    }

    private static Parsed parse(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        if (!"AccountTracker".equals(root.optString("app"))) throw new IllegalArgumentException("wrong app");
        if (root.getInt("format") > FORMAT) throw new IllegalArgumentException("newer format");
        Parsed p = new Parsed();

        JSONObject s = root.getJSONObject("settings");
        p.cycleStartDay = Math.max(1, Math.min(28, s.getInt("cycleStartDay")));
        p.earlySalary = s.optBoolean("earlySalary", true);
        p.rollover = Settings.ROLLOVER_CARRY.equals(s.optString("rollover")) ? Settings.ROLLOVER_CARRY : Settings.ROLLOVER_SAVINGS;
        p.currency = text(s.optString("currency", "₹"), 4);
        p.lastClosedEnd = s.isNull("lastClosedEnd") || !s.has("lastClosedEnd") ? null : LocalDate.ofEpochDay(s.getLong("lastClosedEnd"));

        JSONArray arr = root.getJSONArray("accounts");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Account a = new Account();
            a.id = o.getLong("id");
            a.name = text(o.getString("name"), 80);
            a.type = AccountType.valueOf(o.getString("type"));
            a.emoji = optText(o, "emoji", 16);
            a.color = o.optInt("color");
            a.archived = o.optBoolean("archived");
            a.sortOrder = o.optInt("sortOrder");
            a.note = optText(o, "note", MAX_TEXT);
            a.createdAt = o.optLong("createdAt");
            p.accounts.add(a);
        }
        arr = root.getJSONArray("categories");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Category k = new Category();
            k.id = o.getLong("id");
            k.name = text(o.getString("name"), 80);
            k.kind = TxType.valueOf(o.getString("kind"));
            k.parentId = optLong(o, "parentId");
            k.emoji = optText(o, "emoji", 16);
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
            h.name = text(o.getString("name"), 80);
            h.type = HoldingType.valueOf(o.getString("type"));
            h.institution = optText(o, "institution", 80);
            h.accountId = optLong(o, "accountId");
            h.openingInvested = amount(o.optLong("openingInvested"));
            h.currentValue = amountOrNull(optLong(o, "currentValue"));
            h.valueUpdated = optDate(o, "valueUpdated");
            h.rateBp = Math.max(0, Math.min(10_000, o.optInt("rateBp")));
            h.startDate = optDate(o, "startDate");
            h.maturityDate = optDate(o, "maturityDate");
            h.closed = o.optBoolean("closed");
            h.note = optText(o, "note", MAX_TEXT);
            h.color = o.optInt("color");
            p.holdings.add(h);
        }
        arr = root.getJSONArray("budgets");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Budget b = new Budget();
            b.id = o.getLong("id");
            b.name = text(o.getString("name"), 80);
            b.limitAmount = amount(o.getLong("limitAmount"));
            b.period = Budget.PERIOD_CUSTOM.equals(o.optString("period")) ? Budget.PERIOD_CUSTOM : Budget.PERIOD_CYCLE;
            b.startDate = optDate(o, "startDate");
            b.endDate = optDate(o, "endDate");
            String ids = o.optString("categoryIds", "");
            if (!ids.matches("[0-9,]*")) throw new IllegalArgumentException("categoryIds");
            b.categoryIds = ids;
            b.emoji = optText(o, "emoji", 16);
            b.color = o.optInt("color");
            b.createdAt = o.optLong("createdAt");
            p.budgets.add(b);
        }
        arr = root.getJSONArray("recurring");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            RecurringRule r = new RecurringRule();
            r.id = o.getLong("id");
            r.name = text(o.getString("name"), 80);
            r.kind = TxType.valueOf(o.getString("kind"));
            r.amount = amount(o.getLong("amount"));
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
            p.rules.add(r);
        }
        arr = root.getJSONArray("txns");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            Txn t = new Txn();
            t.id = o.getLong("id");
            t.type = TxType.valueOf(o.getString("type"));
            long amt = o.getLong("amount");
            if (Math.abs(amt) > MAX_ABS_AMOUNT || (t.type != TxType.ADJUST && amt < 0)) {
                throw new IllegalArgumentException("amount");
            }
            t.amount = amt;
            t.date = LocalDate.ofEpochDay(o.getLong("date"));
            t.accountId = o.getLong("accountId");
            t.fund = Fund.valueOf(o.getString("fund"));
            t.toAccountId = optLong(o, "toAccountId");
            t.toFund = o.isNull("toFund") || !o.has("toFund") ? null : Fund.valueOf(o.getString("toFund"));
            if (t.type == TxType.TRANSFER && t.toAccountId == null) throw new IllegalArgumentException("transfer without destination");
            t.categoryId = optLong(o, "categoryId");
            t.holdingId = optLong(o, "holdingId");
            t.note = optText(o, "note", MAX_TEXT);
            t.recurringId = optLong(o, "recurringId");
            t.system = o.optBoolean("system");
            t.createdAt = o.optLong("createdAt");
            t.personId = optLong(o, "personId");
            t.loanId = optLong(o, "loanId");
            if ((t.type.isHolding() || t.type.isLending()) && t.personId == null) throw new IllegalArgumentException("person");
            if (t.type.isLending() && t.loanId == null) throw new IllegalArgumentException("loan");
            p.txns.add(t);
        }
        JSONArray people = root.optJSONArray("persons");
        if (people != null) {
            for (int i = 0; i < people.length(); i++) {
                JSONObject o = people.getJSONObject(i);
                Person pr = new Person();
                pr.id = o.getLong("id");
                pr.name = text(o.getString("name"), 60);
                pr.emoji = optText(o, "emoji", 16);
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
                l.title = text(o.optString("title", ""), 80);
                l.openingPrincipal = amount(o.optLong("openingPrincipal"));
                String it = o.optString("interestType", Loan.INTEREST_NONE);
                if (!it.equals(Loan.INTEREST_NONE) && !it.equals(Loan.INTEREST_SIMPLE) && !it.equals(Loan.INTEREST_FIXED)) {
                    throw new IllegalArgumentException("interestType");
                }
                l.interestType = it;
                l.rateBp = Math.max(0, Math.min(1_000_000, o.optInt("rateBp")));
                l.ratePerMonth = o.optBoolean("ratePerMonth");
                l.fixedInterest = amount(o.optLong("fixedInterest"));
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

    private static String text(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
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

    private static long amount(long v) {
        if (v < 0 || v > MAX_ABS_AMOUNT) throw new IllegalArgumentException("amount");
        return v;
    }

    private static Long amountOrNull(Long v) {
        return v == null ? null : amount(v);
    }
}
