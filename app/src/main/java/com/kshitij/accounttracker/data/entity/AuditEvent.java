package com.kshitij.accounttracker.data.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * v3: a local record of sensitive actions (backup, restore, export, erase) and of automatic
 * corrections (rollover repairs, upgrade steps). It stores what happened, when and the outcome,
 * never a password, PIN or file content. It lives inside the encrypted database.
 */
@Entity(tableName = "audit_event")
public class AuditEvent {
    @PrimaryKey(autoGenerate = true)
    public long id;

    /** Epoch milliseconds. */
    public long at;

    /** e.g. "backup", "restore", "csv_export", "erase", "rollover_repair", "upgrade". */
    @NonNull
    public String action = "";

    /** e.g. "ok", "failed", "cancelled", "approved". */
    @NonNull
    public String outcome = "";

    /** Short, non-secret description. */
    public String detail;
}
