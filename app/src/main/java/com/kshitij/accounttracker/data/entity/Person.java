package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Someone you lend money to, or whose money you hold. Added in DB v2. */
@Entity(tableName = "person")
public class Person {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    public String emoji;
    public String note;
    public boolean archived;
    public long createdAt;
}
