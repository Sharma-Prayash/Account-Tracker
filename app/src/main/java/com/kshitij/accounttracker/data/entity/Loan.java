package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import java.time.LocalDate;

/**
 * Money lent to a person. Money goes out with LEND entries and comes back with LEND_RETURN
 * entries (see {@code LoanCalculator}). Added in DB v2.
 */
@Entity(tableName = "loan", indices = {@Index("personId")})
public class Loan {
    public static final String INTEREST_NONE = "NONE";
    public static final String INTEREST_SIMPLE = "SIMPLE";
    public static final String INTEREST_FIXED = "FIXED";

    @PrimaryKey(autoGenerate = true)
    public long id;

    public long personId;

    /** Short label, e.g. "Bike repair", "Rent advance". */
    @NonNull
    public String title = "";

    /** Lent before you started using the app: owed, but not taken from any account now. */
    public long openingPrincipal;

    @NonNull
    public String interestType = INTEREST_NONE;

    /** Simple-interest rate per YEAR in basis points (2% per month is stored as 2400). */
    public int rateBp;

    /** The rate was entered per month (display only). */
    public boolean ratePerMonth;

    /** For FIXED: the agreed extra amount in paise. */
    public long fixedInterest;

    public LocalDate startDate;
    public LocalDate dueDate;
    public boolean closed;
    public String note;
    public long createdAt;
}
