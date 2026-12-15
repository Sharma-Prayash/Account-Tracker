package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;

/**
 * A scheduled payment: subscription/bill (EXPENSE), SIP/RD instalment (INVEST), salary (INCOME)
 * or a standing transfer (TRANSFER).
 */
@Entity(tableName = "recurring")
public class RecurringRule {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    @NonNull
    public TxType kind = TxType.EXPENSE;

    public long amount;
    public long accountId;

    @NonNull
    public Fund fund = Fund.MONTHLY;

    public Long toAccountId;
    public Fund toFund;
    public Long categoryId;
    public Long holdingId;

    @NonNull
    public Freq freq = Freq.MONTHLY;

    /** Day of month for monthly/quarterly/yearly rules (clamped to short months). */
    public int anchorDay = 1;

    @NonNull
    public LocalDate startDate = AppClock.today();

    /** Next date this rule is due. */
    @NonNull
    public LocalDate nextDue = AppClock.today();

    public LocalDate endDate;
    /** Instalments left (an RD tenure); null = unlimited. */
    public Integer remaining;
    /** Post automatically on the due date; otherwise wait for Pay/Skip on the dashboard. */
    public boolean autoPost = true;
    public boolean active = true;
    public String note;
    /**
     * v2: the due date the user already answered "not yet" for, so the app doesn't keep asking.
     * The instalment then waits in Scheduled payments until it's marked, skipped or cancelled.
     */
    public LocalDate promptedFor;

    /**
     * v3: goes up by one whenever the schedule's details (amount, account, kind, dates, on/off)
     * or its progress (next due date, payments left) change. A confirmation screen remembers the
     * revision it showed, and nothing is written if the schedule changed since.
     */
    @ColumnInfo(defaultValue = "0")
    public long revision;

    public RecurringRule copy() {
        RecurringRule c = new RecurringRule();
        c.id = id;
        c.name = name;
        c.kind = kind;
        c.amount = amount;
        c.accountId = accountId;
        c.fund = fund;
        c.toAccountId = toAccountId;
        c.toFund = toFund;
        c.categoryId = categoryId;
        c.holdingId = holdingId;
        c.freq = freq;
        c.anchorDay = anchorDay;
        c.startDate = startDate;
        c.nextDue = nextDue;
        c.endDate = endDate;
        c.remaining = remaining;
        c.autoPost = autoPost;
        c.active = active;
        c.note = note;
        c.promptedFor = promptedFor;
        c.revision = revision;
        return c;
    }
}
