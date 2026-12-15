package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;

/**
 * One ledger entry. Effect on balances (see {@code Ledger}):
 * INCOME/REDEEM add to (account, fund); EXPENSE/INVEST subtract; TRANSFER moves from
 * (account, fund) to (toAccount, toFund), which can be the same account to move between funds;
 * ADJUST adds its signed amount.
 *
 * <p>An entry dated after today is <i>planned</i>: it is kept and listed, but it changes no
 * current balance until its date arrives (see {@code Snapshot#ledger}).
 */
@Entity(tableName = "txn", indices = {
        @Index("date"), @Index("accountId"), @Index("toAccountId"),
        @Index("categoryId"), @Index("holdingId"), @Index("recurringId"),
        @Index("personId"), @Index("loanId"),
        // v3: one entry per schedule occurrence, whatever date it was actually settled on.
        @Index(value = {"recurringId", "occurrenceDate"}, unique = true),
        @Index("cycleEnd")})
public class Txn {
    /** Posted automatically by a schedule and not yet confirmed by the user. */
    public static final int FLAG_UNVERIFIED = 1;
    /** Was dated in the future when the app was upgraded to v0.3: worth a look. */
    public static final int FLAG_REVIEW_FUTURE = 2;
    /** An automatic entry from an older version that the upgrade couldn't classify safely. */
    public static final int FLAG_REVIEW_LEGACY = 4;
    public static final int REVIEW_FLAGS = FLAG_REVIEW_FUTURE | FLAG_REVIEW_LEGACY;
    /**
     * LEGACY (schema-4 test builds only): "before / after the withdrawal with a value that day".
     * The answer was relative to an unnamed withdrawal, so it could change meaning (R17, R18).
     * Replaced by {@link #daySeq}; converted once and the entries marked for review
     * ({@code DataUpgrade.convertLegacyOrder}). Never written any more.
     */
    public static final int FLAG_BEFORE_SAME_DAY_VALUE = 8;
    /** LEGACY, see {@link #FLAG_BEFORE_SAME_DAY_VALUE}. */
    public static final int FLAG_AFTER_SAME_DAY_VALUE = 16;
    public static final int ORDER_FLAGS = FLAG_BEFORE_SAME_DAY_VALUE | FLAG_AFTER_SAME_DAY_VALUE;

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public TxType type = TxType.EXPENSE;

    /** Paise. Positive, except ADJUST which may be negative. */
    public long amount;

    @NonNull
    public LocalDate date = AppClock.today();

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
    /**
     * v3: for entries posted by a schedule, the due date this entry settles. {@link #date} is when
     * it actually happened, so a late payment can never be mistaken for the next occurrence.
     */
    public LocalDate occurrenceDate;
    /** v3: for the automatic end-of-cycle move to Savings, the last day of the cycle it closes. */
    public LocalDate cycleEnd;
    /** v3: review flags ({@link #FLAG_UNVERIFIED} …). */
    @ColumnInfo(defaultValue = "0")
    public int flags;
    /**
     * v5 (R17/R18): the position of an investment entry (INVEST / REDEEM) among the same
     * investment's entries on the same day. Order within that day is (daySeq, id): 0 for older
     * rows, which therefore keep the order they were entered in. Set only by the repository, which
     * moves just the one entry being saved and keeps every other pair in order.
     */
    @ColumnInfo(defaultValue = "0")
    public long daySeq;

    /**
     * The order of one investment's entries within a day (R17): position, then the order they
     * were entered in. Every screen and calculation uses this one order.
     */
    public static final java.util.Comparator<Txn> DAY_ORDER = (a, b) -> a.daySeq != b.daySeq
            ? Long.compare(a.daySeq, b.daySeq) : Long.compare(a.id, b.id);

    /** An investment money flow (the entries that have a same-day order). */
    public boolean isInvestmentFlow() {
        return holdingId != null && (type == TxType.INVEST || type == TxType.REDEEM);
    }

    public boolean has(int flag) {
        return (flags & flag) != 0;
    }

    /** The automatic end-of-cycle move to Savings. Recalculated by the app, never edited by hand. */
    public boolean isRollover() {
        return cycleEnd != null;
    }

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
        t.occurrenceDate = occurrenceDate;
        t.cycleEnd = cycleEnd;
        t.flags = flags;
        t.daySeq = daySeq;
        return t;
    }
}
