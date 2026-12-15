package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import java.time.LocalDate;

/**
 * v3: what an investment was worth on a day (a market quote / passbook value for the WHOLE
 * position). Valuations are separate from money flows: correcting or deleting an old purchase
 * changes the cost, never a value you entered. A valuation covers every flow dated on or before
 * its date; money added or withdrawn after it is shown on top, labelled as an estimate.
 */
@Entity(tableName = "valuation", indices = {@Index("holdingId")})
public class Valuation {
    /** Carried over from an older version with a value that needs checking (e.g. negative). */
    public static final int FLAG_NEEDS_REVIEW = 1;
    /**
     * R15: entered with a partial withdrawal where you said you don't know what's left. Not a
     * value (its {@link #value} is 0 and means nothing): the investment's value is unknown from
     * then on, until a later value is entered.
     */
    public static final int FLAG_VALUE_UNKNOWN = 2;

    @PrimaryKey(autoGenerate = true)
    public long id;

    public long holdingId;

    /** The day the value applies to. For {@link #unknownDate} rows: the day it was carried over. */
    @NonNull
    public LocalDate date = LocalDate.ofEpochDay(0);

    /** Paise. Never negative for new entries; an older negative value is kept as is, flagged. */
    public long value;

    /** The real date of this value isn't known (carried over from v0.2). */
    public boolean unknownDate;

    public int flags;
    public String note;
    /**
     * Set when this value was entered together with a withdrawal ("what's left after it"): the
     * withdrawal entry's id. Deleting that entry deletes this value too, and moving it moves this.
     */
    public Long txnId;
    public long createdAt;

    public boolean needsReview() {
        return (flags & FLAG_NEEDS_REVIEW) != 0;
    }

    public boolean isUnknownMarker() {
        return (flags & FLAG_VALUE_UNKNOWN) != 0;
    }
}
