package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Balances per (account, fund), computed from the ledger entries, optionally as of a date. */
public final class Ledger {
    private final Map<Long, long[]> balances = new HashMap<>();

    public Ledger(Iterable<Txn> txns) {
        this(txns, null);
    }

    /** @param asOf include only entries dated on or before this day; null = all. */
    public Ledger(Iterable<Txn> txns, LocalDate asOf) {
        for (Txn t : txns) {
            if (asOf == null || !t.date.isAfter(asOf)) apply(t);
        }
    }

    private void add(long account, Fund fund, long delta) {
        long[] b = balances.get(account);
        if (b == null) {
            b = new long[Fund.values().length];
            balances.put(account, b);
        }
        b[fund.ordinal()] += delta;
    }

    private void apply(Txn t) {
        switch (t.type) {
            case INCOME:
            case REDEEM:
            case ADJUST:
            case LEND_RETURN:
                add(t.accountId, t.fund, t.amount);
                break;
            case EXPENSE:
            case INVEST:
            case LEND:
                add(t.accountId, t.fund, -t.amount);
                break;
            case HOLD_IN:
                add(t.accountId, Fund.HELD, t.amount);
                break;
            case HOLD_OUT:
                add(t.accountId, Fund.HELD, -t.amount);
                break;
            case HOLD_MARK:
                add(t.accountId, t.fund, -t.amount);
                add(t.accountId, Fund.HELD, t.amount);
                break;
            case HOLD_RELEASE:
                add(t.accountId, Fund.HELD, -t.amount);
                add(t.accountId, t.fund, t.amount);
                break;
            case TRANSFER:
                add(t.accountId, t.fund, -t.amount);
                if (t.toAccountId != null) {
                    add(t.toAccountId, t.toFund != null ? t.toFund : Fund.MONTHLY, t.amount);
                }
                break;
        }
    }

    public long balance(long accountId, Fund fund) {
        long[] b = balances.get(accountId);
        return b == null ? 0 : b[fund.ordinal()];
    }

    public long accountTotal(long accountId) {
        long[] b = balances.get(accountId);
        if (b == null) return 0;
        long sum = 0;
        for (long v : b) sum += v;
        return sum;
    }

    /** The account total minus money held for others. */
    public long accountOwn(long accountId) {
        return accountTotal(accountId) - balance(accountId, Fund.HELD);
    }

    public long fundTotal(Fund fund) {
        long sum = 0;
        for (long[] b : balances.values()) sum += b[fund.ordinal()];
        return sum;
    }

    public long total() {
        long sum = 0;
        for (long[] b : balances.values()) for (long v : b) sum += v;
        return sum;
    }
}
