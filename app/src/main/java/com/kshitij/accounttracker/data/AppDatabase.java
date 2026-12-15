package com.kshitij.accounttracker.data;

import android.content.Context;

import androidx.room.AutoMigration;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.security.DbKeyManager;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

/**
 * The whole database file is encrypted with SQLCipher (AES-256). The 256-bit key is random,
 * generated once, and stored only wrapped by an Android Keystore key (see {@link DbKeyManager}).
 */
/*
 * UPGRADE RULES (so an update never loses data):
 *  - Never remove or rename a column/table; only add. New columns must be nullable or have a default.
 *  - Bump `version` and add an AutoMigration (or a hand-written Migration) for every change.
 *  - The exported schema JSONs in app/schemas/ are the contract: commit them, never edit them.
 *  - Never call fallbackToDestructiveMigration(): a failed migration must crash, not wipe data.
 *
 * v1 → v2: + tables person, loan; + txn.personId, txn.loanId (+indices); + recurring.promptedFor.
 */
@Database(entities = {Account.class, Category.class, Txn.class, Holding.class, Budget.class, RecurringRule.class,
        Person.class, Loan.class},
        version = 2, exportSchema = true,
        autoMigrations = {@AutoMigration(from = 1, to = 2)})
@TypeConverters(Converters.class)
public abstract class AppDatabase extends RoomDatabase {
    public static final String NAME = "ledger.db";

    private static volatile AppDatabase instance;
    private static boolean libLoaded;

    public abstract AppDao dao();

    public static AppDatabase get(Context context) {
        AppDatabase db = instance;
        if (db != null) return db;
        synchronized (AppDatabase.class) {
            if (instance == null) {
                if (!libLoaded) {
                    System.loadLibrary("sqlcipher");
                    libLoaded = true;
                }
                Context app = context.getApplicationContext();
                byte[] key = DbKeyManager.sqlcipherKey(app);
                SupportOpenHelperFactory factory = new SupportOpenHelperFactory(key);
                instance = Room.databaseBuilder(app, AppDatabase.class, NAME)
                        .openHelperFactory(factory)
                        // One connection only: WAL's connection pool would open extra connections
                        // with the passphrase after SQLCipher may have wiped it from memory.
                        .setJournalMode(JournalMode.TRUNCATE)
                        .build();
            }
            return instance;
        }
    }

    /** Closes the database; the next {@link #get} reopens it (used after a full reset). */
    public static void closeInstance() {
        synchronized (AppDatabase.class) {
            if (instance != null) {
                instance.close();
                instance = null;
            }
        }
    }
}
