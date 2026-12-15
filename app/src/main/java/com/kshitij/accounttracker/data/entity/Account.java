package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.kshitij.accounttracker.domain.AccountType;

import java.time.LocalDate;

@Entity(tableName = "account")
public class Account {
    /**
     * v3: the day the account was closed (balance settled to another account). A closed account
     * keeps its history and stays searchable, but takes no new entries. Archiving is separate:
     * it only hides an account and can be undone at any time.
     */
    public LocalDate closedOn;

    public boolean isClosed() {
        return closedOn != null;
    }

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    @NonNull
    public AccountType type = AccountType.BANK;

    public String emoji;
    public int color;
    public boolean archived;
    public int sortOrder;
    public String note;
    public long createdAt;
}
