package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.kshitij.accounttracker.domain.HoldingType;

import java.time.LocalDate;

/** An investment: a SIP/mutual fund, RD, FD, stocks, PPF… Money goes in with INVEST entries. */
@Entity(tableName = "holding")
public class Holding {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    @NonNull
    public HoldingType type = HoldingType.MUTUAL_FUND;

    public String institution;
    /** Default account the money comes from. */
    public Long accountId;
    /**
     * Principal invested before you started using the app. Counts as invested without debiting any
     * account (that money left your bank long ago).
     */
    public long openingInvested;
    /** Latest known market value in paise; null means "not tracked" (= net invested). */
    public Long currentValue;
    public LocalDate valueUpdated;
    /** Annual interest rate in basis points (7.25% = 725), for RD/FD/PPF. */
    public int rateBp;
    public LocalDate startDate;
    public LocalDate maturityDate;
    public boolean closed;
    public String note;
    public int color;
}
