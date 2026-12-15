package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;

/**
 * One ledger entry. Effect on balances (see {@code Ledger}):
 * INCOME/REDEEM add to (account, fund); EXPENSE/INVEST subtract; TRANSFER moves from
 * (account, fund) to (toAccount, toFund), which can be the same account to move between funds;
 * ADJUST adds its signed amount.
 */
@Entity(tableName = "txn", indices = {
        @Index("date"), @Index("accountId"), @Index("toAccountId"),
        @Index("categoryId"), @Index("holdingId"), @Index("recurringId"),
        @Index("personId"), @Index("loanId")})
public class Txn {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public TxType type = TxType.EXPENSE;

    /** Paise. Positive, except ADJUST which may be negative. */
    public long amount;

    @NonNull
    public LocalDate date = LocalDate.now();

    public long accountId;

    @NonNull
    public Fund fund = Fund.MONTHLY;

    public Long toAccountId;
    public Fund toFund;
    public Long categoryId;
    public Long holdingId;
    public String note;
    /** Set when the entry was posted by a scheduled payment. */
    public Long recurringId;
    /** Created automatically by the app (cycle rollover, opening balance). */
    public boolean system;
    public long createdAt;
    /** v2: the person for LEND / LEND_RETURN / HOLD_* entries. */
    public Long personId;
    /** v2: the loan for LEND / LEND_RETURN entries. */
    public Long loanId;

    public Txn copy() {
        Txn t = new Txn();
        t.id = id;
        t.type = type;
        t.amount = amount;
        t.date = date;
        t.accountId = accountId;
        t.fund = fund;
        t.toAccountId = toAccountId;
        t.toFund = toFund;
        t.categoryId = categoryId;
        t.holdingId = holdingId;
        t.note = note;
        t.recurringId = recurringId;
        t.system = system;
        t.createdAt = createdAt;
        t.personId = personId;
        t.loanId = loanId;
        return t;
    }
}
