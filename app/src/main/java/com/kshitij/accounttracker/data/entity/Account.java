package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import com.kshitij.accounttracker.domain.AccountType;

@Entity(tableName = "account")
public class Account {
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
