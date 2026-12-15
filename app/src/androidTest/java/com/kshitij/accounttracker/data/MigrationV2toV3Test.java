package com.kshitij.accounttracker.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;
import com.kshitij.accounttracker.domain.AppClock;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * A populated v2 database (exactly the schema in app/schemas/…/2.json) is opened by the current
 * app (schema 5): every row and id survives, the new columns start empty, and the one-time data
 * upgrade links, flags and carries over without changing any amount. R13: the same for both
 * schema-3 layouts (the first v0.3 build, and the later one with three more columns), keeping
 * any values already in those columns. Uses a separate, unencrypted file, never the app's own
 * database. Run on an emulator.
 */
@RunWith(AndroidJUnit4.class)
public class MigrationV2toV3Test {
    private static final String NAME = "migration-v2-test.db";

    /** From 2.json (createSql with the table names filled in), plus Room's identity row. */
    private static final String[] V2 = {
            "CREATE TABLE IF NOT EXISTS `account` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `emoji` TEXT, `color` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `note` TEXT, `createdAt` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `category` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `parentId` INTEGER, `emoji` TEXT, `color` INTEGER NOT NULL, `isSalary` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_category_parentId` ON `category` (`parentId`)",
            "CREATE TABLE IF NOT EXISTS `txn` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, `fund` TEXT NOT NULL, `toAccountId` INTEGER, `toFund` TEXT, `categoryId` INTEGER, `holdingId` INTEGER, `note` TEXT, `recurringId` INTEGER, `system` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `personId` INTEGER, `loanId` INTEGER)",
            "CREATE INDEX IF NOT EXISTS `index_txn_date` ON `txn` (`date`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_accountId` ON `txn` (`accountId`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_toAccountId` ON `txn` (`toAccountId`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_categoryId` ON `txn` (`categoryId`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_holdingId` ON `txn` (`holdingId`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_recurringId` ON `txn` (`recurringId`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_personId` ON `txn` (`personId`)",
            "CREATE INDEX IF NOT EXISTS `index_txn_loanId` ON `txn` (`loanId`)",
            "CREATE TABLE IF NOT EXISTS `holding` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `institution` TEXT, `accountId` INTEGER, `openingInvested` INTEGER NOT NULL, `currentValue` INTEGER, `valueUpdated` INTEGER, `rateBp` INTEGER NOT NULL, `startDate` INTEGER, `maturityDate` INTEGER, `closed` INTEGER NOT NULL, `note` TEXT, `color` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `budget` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `limitAmount` INTEGER NOT NULL, `period` TEXT NOT NULL, `startDate` INTEGER, `endDate` INTEGER, `categoryIds` TEXT NOT NULL, `emoji` TEXT, `color` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `recurring` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `amount` INTEGER NOT NULL, `accountId` INTEGER NOT NULL, `fund` TEXT NOT NULL, `toAccountId` INTEGER, `toFund` TEXT, `categoryId` INTEGER, `holdingId` INTEGER, `freq` TEXT NOT NULL, `anchorDay` INTEGER NOT NULL, `startDate` INTEGER NOT NULL, `nextDue` INTEGER NOT NULL, `endDate` INTEGER, `remaining` INTEGER, `autoPost` INTEGER NOT NULL, `active` INTEGER NOT NULL, `note` TEXT, `promptedFor` INTEGER)",
            "CREATE TABLE IF NOT EXISTS `person` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `emoji` TEXT, `note` TEXT, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `loan` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `personId` INTEGER NOT NULL, `title` TEXT NOT NULL, `openingPrincipal` INTEGER NOT NULL, `interestType` TEXT NOT NULL, `rateBp` INTEGER NOT NULL, `ratePerMonth` INTEGER NOT NULL, `fixedInterest` INTEGER NOT NULL, `startDate` INTEGER, `dueDate` INTEGER, `closed` INTEGER NOT NULL, `note` TEXT, `createdAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_loan_personId` ON `loan` (`personId`)",
            "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
            "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '477072f11d37e4583e87b29b7ac7478e')",
    };

    private Context ctx;

    private static long day(String d) {
        return LocalDate.parse(d).toEpochDay();
    }

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        AppClock.set(Clock.fixed(LocalDate.parse("2026-12-15").atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
                ZoneId.systemDefault()));
        ctx.deleteDatabase(NAME);
        File f = ctx.getDatabasePath(NAME);
        File dir = f.getParentFile();
        if (dir != null && !dir.exists()) assertTrue(dir.mkdirs());
        SQLiteDatabase raw = SQLiteDatabase.openOrCreateDatabase(f, null);
        for (String s : V2) raw.execSQL(s);
        raw.execSQL("INSERT INTO account (id,name,type,color,archived,sortOrder,createdAt) VALUES (1,'Bank','BANK',0,0,0,0)");
        raw.execSQL("INSERT INTO holding (id,name,type,openingInvested,currentValue,valueUpdated,rateBp,closed,color) "
                + "VALUES (1,'MF','MUTUAL_FUND',0,1400000," + day("2026-11-01") + ",0,0,0)");
        raw.execSQL("INSERT INTO recurring (id,name,kind,amount,accountId,fund,freq,anchorDay,startDate,nextDue,autoPost,active) "
                + "VALUES (1,'Netflix','EXPENSE',64900,1,'MONTHLY','MONTHLY',5," + day("2026-10-05") + "," + day("2026-12-05") + ",1,1)");
        String txnCols = "INSERT INTO txn (id,type,amount,date,accountId,fund,toAccountId,toFund,holdingId,note,recurringId,system,createdAt) VALUES ";
        raw.execSQL(txnCols + "(10,'ADJUST',2000000," + day("2026-10-01") + ",1,'MONTHLY',NULL,NULL,NULL,'Opening balance',NULL,1,0)");
        raw.execSQL(txnCols + "(11,'TRANSFER',500000," + day("2026-12-04") + ",1,'MONTHLY',1,'SAVINGS',NULL,"
                + "'Unspent from cycle 5 Nov – 4 Dec 2026 moved to savings',NULL,1,0)");
        raw.execSQL(txnCols + "(12,'EXPENSE',64900," + day("2026-11-05") + ",1,'MONTHLY',NULL,NULL,NULL,'Netflix',1,0,0)");
        raw.execSQL(txnCols + "(13,'EXPENSE',250000," + day("2026-12-20") + ",1,'MONTHLY',NULL,NULL,NULL,'Planned',NULL,0,0)");
        raw.execSQL(txnCols + "(14,'INVEST',1000000," + day("2026-10-10") + ",1,'MONTHLY',NULL,NULL,1,NULL,NULL,0,0)");
        raw.setVersion(2);
        raw.close();
    }

    @After
    public void tearDown() {
        AppDatabase.setForTests(null);
        AppClock.set(null);
        ctx.deleteDatabase(NAME);
    }

    @Test
    public void everyRowSurvivesAndTheUpgradeRunsOnce() {
        AppDatabase db = open();
        AppDatabase.setForTests(db);
        try {
            List<Txn> rows = db.dao().txns(); // opens the file: runs 2 → 3 → 4 → 5
            assertEquals(0, db.dao().rule(1).revision);              // entity default
            assertNull(db.dao().config());                           // created by DataUpgrade below
            assertEquals(5, rows.size());
            Txn sweep = db.dao().txn(11);
            assertEquals(500000, sweep.amount);
            assertNull(sweep.cycleEnd); // schema migration alone changes no data
            assertEquals(0, sweep.flags);

            FinanceConfig cfg = DataUpgrade.ensure(ctx, db);
            assertEquals(DataUpgrade.CURRENT, cfg.dataVersion);
            long revision = cfg.revision;

            assertEquals(LocalDate.parse("2026-12-04"), db.dao().txn(11).cycleEnd);
            assertTrue(db.dao().txn(13).has(Txn.FLAG_REVIEW_FUTURE));
            assertFalse(db.dao().txn(10).has(Txn.FLAG_REVIEW_FUTURE));
            assertEquals(LocalDate.parse("2026-11-05"), db.dao().txn(12).occurrenceDate);
            for (Txn t : db.dao().txns()) {
                // amounts untouched
                if (t.id == 10) assertEquals(2000000, t.amount);
                if (t.id == 13) assertEquals(250000, t.amount);
            }
            List<Valuation> vals = db.dao().valuations();
            assertEquals(1, vals.size());
            assertEquals(1400000, vals.get(0).value);
            assertEquals(LocalDate.parse("2026-11-01"), vals.get(0).date); // no flows after: its own date
            assertNotNull(db.dao().holding(1).currentValue);                // original kept

            // A second call changes nothing.
            FinanceConfig again = DataUpgrade.ensure(ctx, db);
            assertEquals(revision, again.revision);
            assertEquals(1, db.dao().valuations().size());
        } finally {
            db.close();
        }
    }

    private AppDatabase open() {
        return Room.databaseBuilder(ctx, AppDatabase.class, NAME).addMigrations(Migrations.ALL)
                .allowMainThreadQueries().build();
    }

    /** Turns the v2 fixture into a schema-3 database in either layout, as those builds left it. */
    private void makeV3(boolean withLaterColumns) {
        SQLiteDatabase raw = SQLiteDatabase.openDatabase(ctx.getDatabasePath(NAME).getPath(), null, SQLiteDatabase.OPEN_READWRITE);
        for (String sql : Migrations.V3_BASE) raw.execSQL(sql);
        raw.execSQL("INSERT INTO finance_config (id,cycleStartDay,salaryDriven,rollover,currency,lastClosedEnd,rolloverFrom,"
                + "dataVersion,revision,updatedAt) VALUES (1,5,1,'SAVINGS','₹'," + day("2026-12-04") + "," + day("2026-11-04")
                + ",3,7,0)"); // data version 3: the v0.3 row upgrade already ran
        raw.execSQL("INSERT INTO valuation (id,holdingId,date,value,unknownDate,flags,note,createdAt) VALUES "
                + "(1,1," + day("2026-11-01") + ",1400000,0,0,NULL,0)");
        if (withLaterColumns) {
            raw.execSQL("ALTER TABLE `finance_config` ADD COLUMN `pendingRepairFrom` INTEGER");
            raw.execSQL("ALTER TABLE `recurring` ADD COLUMN `revision` INTEGER NOT NULL DEFAULT 0");
            raw.execSQL("ALTER TABLE `valuation` ADD COLUMN `txnId` INTEGER");
            raw.execSQL("UPDATE finance_config SET pendingRepairFrom = " + day("2026-11-30"));
            raw.execSQL("UPDATE recurring SET revision = 5");
            raw.execSQL("UPDATE valuation SET txnId = 14");
        }
        raw.setVersion(3);
        raw.close();
    }

    private void assertSameData(AppDatabase db) {
        assertEquals(5, db.dao().txns().size());
        assertEquals(2000000, db.dao().txn(10).amount);
        assertEquals(500000, db.dao().txn(11).amount);
        assertEquals(1, db.dao().accounts().size());
        assertEquals("Netflix", db.dao().rule(1).name);
        assertEquals(1400000, db.dao().valuations().get(0).value);
        FinanceConfig cfg = db.dao().config();
        assertEquals(5, cfg.cycleStartDay);
        assertEquals(LocalDate.parse("2026-12-04"), cfg.lastClosedEnd);
        assertEquals(7, cfg.revision);
    }

    // R13: the first v0.3 layout (without the three later columns) upgrades with safe defaults.
    @Test
    public void firstV3LayoutUpgrades() {
        makeV3(false);
        for (int pass = 0; pass < 2; pass++) { // upgrade, then reopen
            AppDatabase db = open();
            try {
                assertSameData(db);
                assertEquals(0, db.dao().rule(1).revision);
                assertNull(db.dao().config().pendingRepairFrom);
                assertNull(db.dao().valuations().get(0).txnId);
            } finally {
                db.close();
            }
        }
    }

    // R13: the later v0.3 layout (with them) upgrades and keeps their values.
    @Test
    public void laterV3LayoutKeepsItsValues() {
        makeV3(true);
        for (int pass = 0; pass < 2; pass++) {
            AppDatabase db = open();
            try {
                assertSameData(db);
                assertEquals(5, db.dao().rule(1).revision);
                assertEquals(LocalDate.parse("2026-11-30"), db.dao().config().pendingRepairFrom);
                assertEquals(Long.valueOf(14), db.dao().valuations().get(0).txnId);
            } finally {
                db.close();
            }
        }
    }

    // R17/R18: a schema-4 database (the later layout) gains txn.daySeq = 0, keeping everything else.
    @Test
    public void schema4Upgrades() {
        makeV3(true);
        SQLiteDatabase raw = SQLiteDatabase.openDatabase(ctx.getDatabasePath(NAME).getPath(), null, SQLiteDatabase.OPEN_READWRITE);
        raw.setVersion(4);
        raw.close();
        for (int pass = 0; pass < 2; pass++) {
            AppDatabase db = open();
            try {
                assertSameData(db);
                assertEquals(5, db.dao().rule(1).revision);
                for (Txn t : db.dao().txns()) assertEquals(0, t.daySeq);
            } finally {
                db.close();
            }
        }
    }

    // A database at data version 3 runs only the newer data step: nothing is flagged again.
    @Test
    public void dataVersion3RunsOnlyTheNewerStep() {
        makeV3(true);
        AppDatabase db = open();
        AppDatabase.setForTests(db);
        try {
            FinanceConfig cfg = DataUpgrade.ensure(ctx, db);
            assertEquals(DataUpgrade.CURRENT, cfg.dataVersion);
            assertEquals(8, cfg.revision);                               // 7, written once
            assertFalse(db.dao().txn(13).has(Txn.FLAG_REVIEW_FUTURE));   // the row upgrade didn't re-run
            assertNull(db.dao().txn(11).cycleEnd);
            assertEquals(LocalDate.parse("2026-11-30"), cfg.pendingRepairFrom);
            assertEquals(1, db.dao().valuations().size());               // no value carried twice
            assertEquals(8, DataUpgrade.ensure(ctx, db).revision);       // second call: nothing
        } finally {
            db.close();
        }
    }

    // R13: a clean installation creates the current schema directly.
    @Test
    public void cleanInstallCreatesTheCurrentSchema() {
        ctx.deleteDatabase(NAME);
        AppDatabase db = open();
        try {
            assertEquals(0, db.dao().txns().size());
            assertEquals(5, db.getOpenHelper().getReadableDatabase().getVersion());
        } finally {
            db.close();
        }
    }
}
