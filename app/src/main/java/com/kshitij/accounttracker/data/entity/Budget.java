package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity(tableName = "budget")
public class Budget {
    public static final String PERIOD_CYCLE = "CYCLE";
    public static final String PERIOD_CUSTOM = "CUSTOM";

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    public long limitAmount;

    /** CYCLE = repeats every salary cycle; CUSTOM = fixed date range (a trip, a festival). */
    @NonNull
    public String period = PERIOD_CYCLE;

    public LocalDate startDate;
    public LocalDate endDate;

    /** Comma-separated category ids; empty = all expenses. Subcategories are included automatically. */
    @NonNull
    public String categoryIds = "";

    public String emoji;
    public int color;
    public long createdAt;

    @Ignore
    public Set<Long> categorySet() {
        Set<Long> out = new LinkedHashSet<>();
        for (String s : categoryIds.split(",")) {
            s = s.trim();
            if (s.isEmpty()) continue;
            try {
                out.add(Long.parseLong(s));
            } catch (NumberFormatException ignored) {
                // skip corrupt entries
            }
        }
        return out;
    }

    @Ignore
    public void setCategorySet(Set<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        categoryIds = sb.toString();
    }
}
