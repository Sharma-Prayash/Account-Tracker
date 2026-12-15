package com.kshitij.accounttracker.data;

import androidx.room.TypeConverter;

import com.kshitij.accounttracker.domain.AccountType;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.HoldingType;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;

/** Dates are stored as epoch days; enums by name, so reordering an enum never corrupts data. */
public final class Converters {
    @TypeConverter
    public static Long fromDate(LocalDate d) {
        return d == null ? null : d.toEpochDay();
    }

    @TypeConverter
    public static LocalDate toDate(Long v) {
        return v == null ? null : LocalDate.ofEpochDay(v);
    }

    @TypeConverter
    public static String fromTxType(TxType v) {
        return v == null ? null : v.name();
    }

    @TypeConverter
    public static TxType toTxType(String v) {
        return v == null ? null : TxType.valueOf(v);
    }

    @TypeConverter
    public static String fromFund(Fund v) {
        return v == null ? null : v.name();
    }

    @TypeConverter
    public static Fund toFund(String v) {
        return v == null ? null : Fund.valueOf(v);
    }

    @TypeConverter
    public static String fromFreq(Freq v) {
        return v == null ? null : v.name();
    }

    @TypeConverter
    public static Freq toFreq(String v) {
        return v == null ? null : Freq.valueOf(v);
    }

    @TypeConverter
    public static String fromAccountType(AccountType v) {
        return v == null ? null : v.name();
    }

    @TypeConverter
    public static AccountType toAccountType(String v) {
        return v == null ? null : AccountType.valueOf(v);
    }

    @TypeConverter
    public static String fromHoldingType(HoldingType v) {
        return v == null ? null : v.name();
    }

    @TypeConverter
    public static HoldingType toHoldingType(String v) {
        return v == null ? null : HoldingType.valueOf(v);
    }
}
