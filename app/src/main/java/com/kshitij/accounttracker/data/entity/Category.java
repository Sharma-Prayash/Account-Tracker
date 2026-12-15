package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.kshitij.accounttracker.domain.TxType;

/** Expense or income category. A category with a parentId is a subcategory (one level deep). */
@Entity(tableName = "category", indices = {@Index("parentId")})
public class Category {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    /** EXPENSE or INCOME. */
    @NonNull
    public TxType kind = TxType.EXPENSE;

    public Long parentId;
    public String emoji;
    public int color;
    /** Income in this category counts as salary (it can start a cycle early). */
    public boolean isSalary;
    public boolean archived;
    public int sortOrder;
}
