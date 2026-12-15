package com.kshitij.accounttracker.data;

import android.content.Context;

import androidx.sqlite.db.SimpleSQLiteQuery;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The transaction list's filters, run in the database a page at a time instead of loading every
 * entry. Pages are ordered by (date, id) newest first and continue from the last row shown (a
 * keyset, not an offset), so rows sharing a date are never skipped or repeated. Every value is
 * a bound argument; the SQL text is built only from fixed fragments.
 */
public final class TxnQuery {
    public static final int PAGE = 200;

    public LocalDate from;
    public LocalDate to;
    public TxType type;
    public boolean investOnly;
    public boolean peopleOnly;
    public boolean unverifiedOnly;
    /** Only entries dated after this day (planned). */
    public LocalDate plannedAfter;
    public Long accountId;
    private String text = "";
    private final Set<Long> textCategories = new HashSet<>();
    private final Set<Long> textAccounts = new HashSet<>();
    private final Set<Long> textHoldings = new HashSet<>();
    private final Set<Long> textPersons = new HashSet<>();
    private Long textAmount;

    /**
     * Free-text search over notes, category, account, investment and person names, or an exact
     * amount if the text is a number. Names are matched here against the (small) lookup tables.
     */
    public void setText(String query, Snapshot lookups) {
        text = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        textCategories.clear();
        textAccounts.clear();
        textHoldings.clear();
        textPersons.clear();
        textAmount = null;
        if (text.isEmpty()) return;
        for (Category c : lookups.categories) {
            String label = lookups.categoryLabel(c.id);
            if (label != null && label.toLowerCase(Locale.ROOT).contains(text)) textCategories.add(c.id);
        }
        for (Account a : lookups.accounts) if (a.name.toLowerCase(Locale.ROOT).contains(text)) textAccounts.add(a.id);
        for (Holding h : lookups.holdings) if (h.name.toLowerCase(Locale.ROOT).contains(text)) textHoldings.add(h.id);
        for (Person p : lookups.persons) if (p.name.toLowerCase(Locale.ROOT).contains(text)) textPersons.add(p.id);
        try {
            textAmount = Money.parse(text);
        } catch (NumberFormatException ignored) {
            textAmount = null;
        }
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static void in(StringBuilder sql, String column, Collection<Long> ids, List<Object> args) {
        sql.append(" OR ").append(column).append(" IN (");
        boolean first = true;
        for (Long id : ids) {
            if (!first) sql.append(',');
            sql.append('?');
            args.add(id);
            first = false;
        }
        sql.append(')');
    }

    private void where(StringBuilder sql, List<Object> args) {
        sql.append(" WHERE 1 = 1");
        if (from != null) {
            sql.append(" AND date >= ?");
            args.add(from.toEpochDay());
        }
        if (to != null) {
            sql.append(" AND date <= ?");
            args.add(to.toEpochDay());
        }
        if (plannedAfter != null) {
            sql.append(" AND date > ?");
            args.add(plannedAfter.toEpochDay());
        }
        if (type != null) {
            sql.append(" AND type = ?");
            args.add(type.name());
        }
        if (investOnly) sql.append(" AND type IN ('INVEST', 'REDEEM')");
        if (peopleOnly) sql.append(" AND personId IS NOT NULL");
        if (unverifiedOnly) sql.append(" AND (flags & ").append(Txn.FLAG_UNVERIFIED).append(") != 0");
        if (accountId != null) {
            sql.append(" AND (accountId = ? OR toAccountId = ?)");
            args.add(accountId);
            args.add(accountId);
        }
        if (!text.isEmpty()) {
            sql.append(" AND (LOWER(note) LIKE ? ESCAPE '\\'");
            args.add("%" + escapeLike(text) + "%");
            if (!textCategories.isEmpty()) in(sql, "categoryId", textCategories, args);
            if (!textAccounts.isEmpty()) {
                in(sql, "accountId", textAccounts, args);
                in(sql, "toAccountId", textAccounts, args);
            }
            if (!textHoldings.isEmpty()) in(sql, "holdingId", textHoldings, args);
            if (!textPersons.isEmpty()) in(sql, "personId", textPersons, args);
            if (textAmount != null && textAmount > 0) {
                sql.append(" OR amount = ? OR amount = ?");
                args.add(textAmount);
                args.add(-textAmount);
            }
            sql.append(')');
        }
    }

    /** One page, newest first, continuing after (afterDate, afterId) when given. */
    public List<Txn> page(Context c, LocalDate afterDate, Long afterId, int limit) {
        long t0 = Perf.start();
        StringBuilder sql = new StringBuilder("SELECT * FROM txn");
        List<Object> args = new ArrayList<>();
        where(sql, args);
        if (afterDate != null && afterId != null) {
            sql.append(" AND (date < ? OR (date = ? AND id < ?))");
            args.add(afterDate.toEpochDay());
            args.add(afterDate.toEpochDay());
            args.add(afterId);
        }
        sql.append(" ORDER BY date DESC, id DESC LIMIT ?");
        args.add(limit);
        List<Txn> out = AppDatabase.get(c).dao().queryTxns(new SimpleSQLiteQuery(sql.toString(), args.toArray()));
        Perf.log("txn-page", t0, out.size() + " rows");
        return out;
    }

    /** Income / expense totals and the row count for the current filters (all pages). */
    public static final class Totals {
        public long income;
        public long expense;
        public int count;
    }

    public Totals totals(Context c) {
        StringBuilder sql = new StringBuilder("SELECT type AS type, SUM(amount) AS total, COUNT(*) AS n FROM txn");
        List<Object> args = new ArrayList<>();
        where(sql, args);
        sql.append(" GROUP BY type");
        Totals t = new Totals();
        for (AppDao.TypeTotal row : AppDatabase.get(c).dao().queryTotals(new SimpleSQLiteQuery(sql.toString(), args.toArray()))) {
            t.count += row.n;
            if (TxType.INCOME.name().equals(row.type)) t.income += row.total;
            else if (TxType.EXPENSE.name().equals(row.type)) t.expense += row.total;
        }
        return t;
    }

    public static int countAll(Context c) {
        return AppDatabase.get(c).dao().txnCount();
    }
}
