package com.kshitij.accounttracker.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.RawQuery;
import androidx.room.Update;
import androidx.sqlite.db.SupportSQLiteQuery;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.AuditEvent;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;

import java.time.LocalDate;
import java.util.List;

/**
 * All queries are parameterised (bound arguments), so there is no SQL-injection surface. The one
 * raw query (the transaction list's filters) is built from fixed fragments with bound arguments.
 */
@Dao
public interface AppDao {
    // ---- accounts
    @Query("SELECT * FROM account ORDER BY archived, sortOrder, id")
    List<Account> accounts();

    @Query("SELECT * FROM account WHERE id = :id")
    Account account(long id);

    @Insert
    long insert(Account a);

    @Update
    void update(Account a);

    @Query("DELETE FROM account WHERE id = :id")
    void deleteAccount(long id);

    @Query("SELECT COUNT(*) FROM recurring WHERE accountId = :id OR toAccountId = :id")
    int ruleCountForAccount(long id);

    @Query("SELECT * FROM recurring WHERE active = 1 AND (accountId = :id OR toAccountId = :id)")
    List<RecurringRule> activeRulesForAccount(long id);

    // ---- categories
    @Query("SELECT * FROM category ORDER BY kind, sortOrder, name")
    List<Category> categories();

    @Insert
    long insert(Category c);

    @Update
    void update(Category c);

    @Delete
    void delete(Category c);

    @Query("SELECT COUNT(*) FROM category")
    int categoryCount();

    // ---- transactions
    @Query("SELECT * FROM txn ORDER BY date DESC, id DESC")
    List<Txn> txns();

    @Query("SELECT * FROM txn WHERE id = :id")
    Txn txn(long id);

    @Insert
    long insert(Txn t);

    /** Returns -1 when the row would duplicate a schedule occurrence (unique index). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertIgnore(Txn t);

    @Update
    void update(Txn t);

    @Delete
    void delete(Txn t);

    @Query("SELECT COUNT(*) FROM txn")
    int txnCount();

    @Query("SELECT COUNT(*) FROM txn WHERE accountId = :id OR toAccountId = :id")
    int txnCountForAccount(long id);

    @Query("SELECT * FROM txn WHERE accountId = :id OR toAccountId = :id")
    List<Txn> txnsForAccount(long id);

    @Query("SELECT COUNT(*) FROM txn WHERE categoryId = :id")
    int txnCountForCategory(long id);

    @Query("SELECT COUNT(*) FROM txn WHERE holdingId = :id")
    int txnCountForHolding(long id);

    @Query("SELECT * FROM txn WHERE personId = :id")
    List<Txn> txnsForPerson(long id);

    @Query("SELECT * FROM txn WHERE recurringId = :ruleId AND occurrenceDate = :occurrence LIMIT 1")
    Txn occurrence(long ruleId, LocalDate occurrence);

    @Query("SELECT * FROM txn WHERE (flags & 1) != 0 ORDER BY date DESC, id DESC")
    List<Txn> unverifiedTxns();

    /**
     * Dates of salary that has actually been received: dated on or before {@code asOf} and not an
     * unconfirmed automatic posting (flag 1 = {@code Txn.FLAG_UNVERIFIED}). Same rule as
     * {@code Snapshot.salaryDates}.
     */
    @Query("SELECT date FROM txn WHERE type = 'INCOME' AND categoryId IN (:categoryIds) AND date <= :asOf AND (flags & 1) = 0")
    List<LocalDate> incomeDatesIn(List<Long> categoryIds, LocalDate asOf);

    /** The transaction list: filters and the continuation key are bound arguments. */
    @RawQuery
    List<Txn> queryTxns(SupportSQLiteQuery query);

    /** Totals per type for the transaction list's filters. */
    @RawQuery
    List<TypeTotal> queryTotals(SupportSQLiteQuery query);

    /** One row of {@link #queryTotals}. */
    final class TypeTotal {
        public String type;
        public long total;
        public int n;
    }

    // ---- holdings
    @Query("SELECT * FROM holding ORDER BY closed, name")
    List<Holding> holdings();

    @Query("SELECT * FROM holding WHERE id = :id")
    Holding holding(long id);

    @Insert
    long insert(Holding h);

    @Update
    void update(Holding h);

    @Delete
    void delete(Holding h);

    @Query("UPDATE holding SET accountId = NULL WHERE accountId = :accountId")
    void unlinkHoldings(long accountId);

    // ---- valuations (v3)
    @Query("SELECT * FROM valuation ORDER BY holdingId, date, id")
    List<Valuation> valuations();

    @Query("SELECT * FROM valuation WHERE id = :id")
    Valuation valuation(long id);

    @Query("SELECT COUNT(*) FROM valuation WHERE holdingId = :holdingId")
    int valuationCount(long holdingId);

    @Insert
    long insert(Valuation v);

    @Delete
    void delete(Valuation v);

    @Query("DELETE FROM valuation WHERE holdingId = :holdingId")
    void deleteValuationsFor(long holdingId);

    @Update
    void update(Valuation v);

    /** One investment's money flows on one day (R16: their order relative to a withdrawal). */
    @Query("SELECT * FROM txn WHERE holdingId = :holdingId AND date = :date AND type IN ('INVEST', 'REDEEM') ORDER BY id")
    List<Txn> holdingFlowsOn(long holdingId, LocalDate date);

    /** The value(s) entered together with a withdrawal (see {@code Valuation.txnId}). */
    @Query("SELECT * FROM valuation WHERE txnId = :txnId")
    List<Valuation> valuationsForTxn(long txnId);

    // ---- budgets
    @Query("SELECT * FROM budget ORDER BY id")
    List<Budget> budgets();

    @Insert
    long insert(Budget b);

    @Update
    void update(Budget b);

    @Delete
    void delete(Budget b);

    // ---- recurring
    @Query("SELECT * FROM recurring ORDER BY active DESC, nextDue, name")
    List<RecurringRule> rules();

    @Query("SELECT * FROM recurring WHERE id = :id")
    RecurringRule rule(long id);

    @Insert
    long insert(RecurringRule r);

    @Update
    void update(RecurringRule r);

    @Delete
    void delete(RecurringRule r);

    // ---- people (v2)
    @Query("SELECT * FROM person ORDER BY archived, name COLLATE NOCASE")
    List<Person> persons();

    @Query("SELECT * FROM person WHERE id = :id")
    Person person(long id);

    @Insert
    long insert(Person p);

    @Update
    void update(Person p);

    @Delete
    void delete(Person p);

    @Query("SELECT COUNT(*) FROM txn WHERE personId = :id")
    int txnCountForPerson(long id);

    // ---- loans (v2)
    @Query("SELECT * FROM loan ORDER BY closed, startDate DESC, id DESC")
    List<Loan> loans();

    @Query("SELECT * FROM loan WHERE id = :id")
    Loan loan(long id);

    @Insert
    long insert(Loan l);

    @Update
    void update(Loan l);

    @Delete
    void delete(Loan l);

    @Query("SELECT COUNT(*) FROM txn WHERE loanId = :id")
    int txnCountForLoan(long id);

    @Query("SELECT COUNT(*) FROM loan WHERE personId = :id")
    int loanCountForPerson(long id);

    // ---- finance settings (v3)
    @Query("SELECT * FROM finance_config WHERE id = 1")
    FinanceConfig config();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void putConfig(FinanceConfig c);

    // ---- audit log (v3)
    @Insert
    long insert(AuditEvent e);

    @Query("SELECT * FROM audit_event ORDER BY at DESC, id DESC LIMIT :limit")
    List<AuditEvent> audit(int limit);

    @Query("DELETE FROM audit_event")
    void clearAudit();

    @Query("DELETE FROM audit_event WHERE id NOT IN (SELECT id FROM audit_event ORDER BY at DESC, id DESC LIMIT :keep)")
    void pruneAudit(int keep);

    // ---- restore / reset
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertPersons(List<Person> v);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertLoans(List<Loan> v);

    @Query("DELETE FROM person")
    void clearPersons();

    @Query("DELETE FROM loan")
    void clearLoans();

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertAccounts(List<Account> v);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertCategories(List<Category> v);

    /** ABORT, not REPLACE: a duplicate id or schedule occurrence must fail the restore, not drop a row. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertTxns(List<Txn> v);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertHoldings(List<Holding> v);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertBudgets(List<Budget> v);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertRules(List<RecurringRule> v);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertValuations(List<Valuation> v);

    @Query("DELETE FROM txn")
    void clearTxns();

    @Query("DELETE FROM account")
    void clearAccounts();

    @Query("DELETE FROM category")
    void clearCategories();

    @Query("DELETE FROM holding")
    void clearHoldings();

    @Query("DELETE FROM budget")
    void clearBudgets();

    @Query("DELETE FROM recurring")
    void clearRules();

    @Query("DELETE FROM valuation")
    void clearValuations();
}
