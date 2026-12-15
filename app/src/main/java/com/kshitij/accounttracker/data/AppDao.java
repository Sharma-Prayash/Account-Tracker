package com.kshitij.accounttracker.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;

import java.util.List;

/** All queries are parameterised by Room at compile time, so there is no SQL-injection surface. */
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

    @Update
    void update(Txn t);

    @Delete
    void delete(Txn t);

    @Query("SELECT COUNT(*) FROM txn WHERE accountId = :id OR toAccountId = :id")
    int txnCountForAccount(long id);

    @Query("DELETE FROM txn WHERE accountId = :id OR toAccountId = :id")
    void deleteTxnsForAccount(long id);

    @Query("SELECT COUNT(*) FROM txn WHERE categoryId = :id")
    int txnCountForCategory(long id);

    @Query("SELECT COUNT(*) FROM txn WHERE holdingId = :id")
    int txnCountForHolding(long id);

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

    @Query("DELETE FROM recurring WHERE accountId = :id OR toAccountId = :id")
    void deleteRulesForAccount(long id);

    // ---- people (v2)
    @Query("SELECT * FROM person ORDER BY archived, name COLLATE NOCASE")
    List<Person> persons();

    @Insert
    long insert(Person p);

    @Update
    void update(Person p);

    @Delete
    void delete(Person p);

    @Query("SELECT COUNT(*) FROM txn WHERE personId = :id")
    int txnCountForPerson(long id);

    @Query("SELECT COUNT(*) FROM txn WHERE personId IS NOT NULL AND (accountId = :id OR toAccountId = :id)")
    int peopleTxnCountForAccount(long id);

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

    // ---- restore / reset
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertPersons(List<Person> v);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertLoans(List<Loan> v);

    @Query("DELETE FROM person")
    void clearPersons();

    @Query("DELETE FROM loan")
    void clearLoans();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAccounts(List<Account> v);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertCategories(List<Category> v);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertTxns(List<Txn> v);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertHoldings(List<Holding> v);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertBudgets(List<Budget> v);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertRules(List<RecurringRule> v);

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
}
