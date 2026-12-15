package com.kshitij.accounttracker.data;

import android.database.Cursor;

import androidx.annotation.NonNull;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import java.util.HashSet;
import java.util.Set;

/**
 * Hand-written schema steps (R13). Every step only adds; nothing is dropped, renamed or rewritten.
 *
 * <p><b>Why 2 → 3 is hand-written.</b> Schema 3 exists in two layouts: the first v0.3 build, and
 * the same plus three columns added afterwards (finance_config.pendingRepairFrom,
 * recurring.revision, valuation.txnId) while the version number stayed 3. Neither layout's schema
 * file was kept, so Room can't generate a 2 → 3 step any more. {@link #MIGRATION_2_3} builds the
 * FIRST layout exactly as that build's automatic migration did. {@link #MIGRATION_3_4} then adds
 * whichever of the three columns are missing; {@link #MIGRATION_4_5} adds txn.daySeq. A database
 * in either layout reaches the same
 * schema, and values already in those columns are kept.
 */
public final class Migrations {
    private Migrations() {}

    /** Schema 2 → the first schema-3 layout. Purely additive. */
    public static final String[] V3_BASE = {
            "ALTER TABLE `account` ADD COLUMN `closedOn` INTEGER",
            "ALTER TABLE `txn` ADD COLUMN `occurrenceDate` INTEGER",
            "ALTER TABLE `txn` ADD COLUMN `cycleEnd` INTEGER",
            "ALTER TABLE `txn` ADD COLUMN `flags` INTEGER NOT NULL DEFAULT 0",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_txn_recurringId_occurrenceDate` ON `txn` (`recurringId`, `occurrenceDate`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_cycleEnd` ON `txn` (`cycleEnd`)",
            "CREATE TABLE IF NOT EXISTS `valuation` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `holdingId` INTEGER NOT NULL, "
                    + "`date` INTEGER NOT NULL, `value` INTEGER NOT NULL, `unknownDate` INTEGER NOT NULL, `flags` INTEGER NOT NULL, "
                    + "`note` TEXT, `createdAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_valuation_holdingId` ON `valuation` (`holdingId`)",
            "CREATE TABLE IF NOT EXISTS `finance_config` (`id` INTEGER NOT NULL, `cycleStartDay` INTEGER NOT NULL, "
                    + "`salaryDriven` INTEGER NOT NULL, `rollover` TEXT NOT NULL, `currency` TEXT NOT NULL, `lastClosedEnd` INTEGER, "
                    + "`rolloverFrom` INTEGER, `dataVersion` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, "
                    + "PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `audit_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, "
                    + "`action` TEXT NOT NULL, `outcome` TEXT NOT NULL, `detail` TEXT)",
    };

    /** The three columns added to schema 3 later: {table, column, definition}. */
    static final String[][] V4_COLUMNS = {
            {"finance_config", "pendingRepairFrom", "INTEGER"},              // nullable: no history invented
            {"recurring", "revision", "INTEGER NOT NULL DEFAULT 0"},         // same as the entity default
            {"valuation", "txnId", "INTEGER"},                               // nullable link
    };

    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            for (String sql : V3_BASE) db.execSQL(sql);
        }
    };

    /** Adds only the columns that aren't there yet, so both schema-3 layouts upgrade safely. */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            addMissingV4Columns(db);
        }
    };

    /** Schema 5 (R17/R18): each investment entry's position within its day. */
    static final String[][] V5_COLUMNS = {
            {"txn", "daySeq", "INTEGER NOT NULL DEFAULT 0"},                 // same as the entity default
    };

    /** Adds txn.daySeq if missing (0 = keep the order the entries were made in). */
    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            addMissing(db, V5_COLUMNS);
        }
    };

    /** Every hand-written step, for the app and for tests. */
    public static final Migration[] ALL = {MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5};

    static void addMissingV4Columns(SupportSQLiteDatabase db) {
        addMissing(db, V4_COLUMNS);
    }

    private static void addMissing(SupportSQLiteDatabase db, String[][] cols) {
        for (String[] c : cols) {
            if (!columns(db, c[0]).contains(c[1])) {
                db.execSQL("ALTER TABLE `" + c[0] + "` ADD COLUMN `" + c[1] + "` " + c[2]);
            }
        }
    }

    /** Column names of a table (fixed table names only: never user input). */
    static Set<String> columns(SupportSQLiteDatabase db, String table) {
        Set<String> out = new HashSet<>();
        try (Cursor c = db.query("PRAGMA table_info(`" + table + "`)")) {
            int name = c.getColumnIndexOrThrow("name");
            while (c.moveToNext()) out.add(c.getString(name));
        }
        return out;
    }
}
