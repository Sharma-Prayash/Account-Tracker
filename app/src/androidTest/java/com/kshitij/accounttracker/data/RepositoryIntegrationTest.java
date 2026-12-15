package com.kshitij.accounttracker.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Ledger;
import com.kshitij.accounttracker.domain.RolloverPlanner;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.domain.TxnValidator;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Repository rules against a real Room database (in memory, not encrypted, never the app's own
 * data). Run on an emulator: {@code ./gradlew connectedDebugAndroidTest}.
 */
@RunWith(AndroidJUnit4.class)
public class RepositoryIntegrationTest {
    private static final long R = 100;
    private Context ctx;
    private AppDatabase db;
    private Repository repo;

    private static void freeze(String date) {
        AppClock.set(Clock.fixed(LocalDate.parse(date).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
                ZoneId.systemDefault()));
    }

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase.class).allowMainThreadQueries().build();
        AppDatabase.setForTests(db);
        // A known config, already upgraded: preferences on the device are never read or changed.
        FinanceConfig c = new FinanceConfig();
        c.cycleStartDay = 5;
        c.salaryDriven = false;
        c.dataVersion = DataUpgrade.CURRENT;
        db.dao().putConfig(c);
        repo = Repository.of(ctx);
        freeze("2026-12-15");
    }

    @After
    public void tearDown() {
        AppClock.set(null);
        AppDatabase.setForTests(null);
        db.close();
    }

    private long account(String name, long monthlyRupees) {
        Account a = new Account();
        a.name = name;
        return repo.createAccount(a, monthlyRupees * R, 0, 0);
    }

    private long total(long accountId) {
        return new Ledger(db.dao().txns(), AppClock.today()).accountTotal(accountId);
    }

    private Txn transfer(long from, long to, long rupees) {
        Txn t = new Txn();
        t.type = TxType.TRANSFER;
        t.amount = rupees * R;
        t.accountId = from;
        t.fund = Fund.MONTHLY;
        t.toAccountId = to;
        t.toFund = Fund.MONTHLY;
        t.date = AppClock.today();
        return t;
    }

    // ---------------------------------------------------------------- F02

    @Test
    public void usedAccountCantBeDeletedAndClosingKeepsOtherBalances() {
        long sbi = account("SBI", 20_000);
        long hdfc = account("HDFC", 5_000);
        long axis = account("Axis", 0);
        Txn t = transfer(sbi, hdfc, 5_000);
        repo.saveTxn(t);
        assertEquals(10_000 * R, total(hdfc));

        assertEquals(Repository.DeleteResult.HAS_ENTRIES, repo.deleteAccount(sbi));
        assertEquals(10_000 * R, total(hdfc));

        repo.closeAccount(sbi, axis);
        assertEquals(10_000 * R, total(hdfc));        // untouched
        assertEquals(15_000 * R, total(axis));        // SBI's 15,000 settled here
        assertEquals(0, total(sbi));
        assertNotNull(db.dao().txn(t.id));            // the transfer is still there
        assertNotNull(db.dao().account(sbi).closedOn);

        // A closed account takes no new entries.
        try {
            repo.saveTxn(transfer(sbi, hdfc, 1));
            fail("closed account accepted an entry");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
    }

    @Test
    public void emptyAccountCanBeDeleted() {
        long empty = account("Empty", 0);
        assertEquals(Repository.DeleteResult.DELETED, repo.deleteAccount(empty));
        assertNull(db.dao().account(empty));
    }

    // ---------------------------------------------------------------- I01

    @Test
    public void heldRuleRejectsWithoutPartialWrite() {
        long acc = account("Bank", 1_000);
        Person p = new Person();
        p.name = "A";
        repo.savePerson(p);
        Txn in = new Txn();
        in.type = TxType.HOLD_IN;
        in.amount = 600 * R;
        in.accountId = acc;
        in.fund = Fund.HELD;
        in.personId = p.id;
        in.date = AppClock.today();
        repo.saveTxn(in);
        Txn out = in.copy();
        out.id = 0;
        out.type = TxType.HOLD_OUT;
        out.amount = 400 * R;
        repo.saveTxn(out);

        Txn smaller = db.dao().txn(in.id);
        smaller.amount = 300 * R;
        try {
            repo.saveTxn(smaller);
            fail("receipt reduced below what was paid out");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
        assertEquals(600 * R, db.dao().txn(in.id).amount); // nothing written
        try {
            repo.deleteTxn(in.id);
            fail("receipt deleted after a payout");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
        assertNotNull(db.dao().txn(in.id));
    }

    // ---------------------------------------------------------------- F07 / I03

    @Test
    public void eachOccurrenceIsPostedOnceAndMarkedUnverified() {
        long acc = account("Bank", 10_000);
        Holding h = new Holding();
        h.name = "SIP";
        repo.saveHolding(h, null, null);
        RecurringRule r = new RecurringRule();
        r.name = "SIP";
        r.kind = TxType.INVEST;
        r.amount = 1_000 * R;
        r.accountId = acc;
        r.holdingId = h.id;
        r.freq = Freq.MONTHLY;
        r.anchorDay = 1;
        r.startDate = LocalDate.parse("2026-10-01");
        r.autoPost = true;
        repo.saveRule(r, true);

        MaintenanceRunner.run(ctx);
        MaintenanceRunner.run(ctx); // twice: nothing posted twice
        int n = 0;
        for (Txn t : db.dao().txns()) {
            if (t.recurringId != null && t.recurringId == r.id) {
                n++;
                assertTrue(t.has(Txn.FLAG_UNVERIFIED));
                assertNotNull(t.occurrenceDate);
            }
        }
        assertEquals(3, n); // 1 Oct, 1 Nov, 1 Dec

        // A late, hand-marked payment settles the current occurrence, never a new one.
        RecurringRule stored = db.dao().rule(r.id);
        assertEquals(LocalDate.parse("2027-01-01"), stored.nextDue);
    }

    // ---------------------------------------------------------------- F06

    @Test
    public void backdatedEntryRepairsTheClosedCycleOnce() {
        long acc = account("Bank", 0);
        FinanceConfig c = db.dao().config();
        c.lastClosedEnd = LocalDate.parse("2026-12-04");
        c.rolloverFrom = LocalDate.parse("2026-12-04");
        db.dao().putConfig(c);
        Txn salary = new Txn();
        salary.type = TxType.INCOME;
        salary.amount = 10_000 * R;
        salary.accountId = acc;
        salary.fund = Fund.MONTHLY;
        salary.date = LocalDate.parse("2026-12-05");
        repo.saveTxn(salary);
        Txn spend = salary.copy();
        spend.id = 0;
        spend.type = TxType.EXPENSE;
        spend.amount = 5_000 * R;
        spend.date = LocalDate.parse("2026-12-10");
        repo.saveTxn(spend);

        freeze("2027-01-15");
        MaintenanceRunner.run(ctx);
        assertEquals(5_000 * R, rollover(acc));

        Txn late = spend.copy();
        late.id = 0;
        late.amount = 2_000 * R;
        late.date = LocalDate.parse("2026-12-20");
        List<RolloverPlanner.Change> preview = repo.previewSave(late);
        assertEquals(1, preview.size());
        assertEquals(5_000 * R, rollover(acc));           // preview writes nothing
        repo.saveTxn(late);
        assertEquals(3_000 * R, rollover(acc));
        long id = rolloverId(acc);
        MaintenanceRunner.run(ctx);
        assertEquals(3_000 * R, rollover(acc));
        assertEquals(id, rolloverId(acc));                // updated in place, same id
    }

    private long rollover(long acc) {
        for (Txn t : db.dao().txns()) if (t.isRollover() && t.accountId == acc) return t.amount;
        return 0;
    }

    private long rolloverId(long acc) {
        for (Txn t : db.dao().txns()) if (t.isRollover() && t.accountId == acc) return t.id;
        return -1;
    }

    // ---------------------------------------------------------------- F03 / I04

    @Test
    public void backupRoundTripsExactly() {
        long acc = account("Bank", 12_345);
        Holding h = new Holding();
        h.name = "Fund";
        repo.saveHolding(h, 14_000 * R, AppClock.today());
        repo.saveTxn(transfer(acc, account("Card", 0), 345));
        BackupManager.Export ex = BackupManager.export(ctx);
        BackupManager.verifyRoundTrip(ex.json, ex);

        BackupManager.Staged staged = BackupManager.stage(ex.json);
        repo.wipeAll();
        BackupManager.apply(ctx, staged);
        BackupManager.Export again = BackupManager.export(ctx);
        assertEquals(ex.summary, again.summary);
        assertEquals(12_000 * R, total(acc));
        assertEquals(1, db.dao().valuations().size());
    }

    // R3: a verified backup keeps every character.
    @Test
    public void longTextSurvivesTheVerifiedRoundTrip() {
        long acc = account("Bank", 100);
        StringBuilder note = new StringBuilder();
        for (int i = 0; i < TxnValidator.MAX_NOTE - 6; i++) note.append('n');
        note.append("SUFFIX");
        Txn t = new Txn();
        t.type = TxType.ADJUST;
        t.amount = 5 * R;
        t.accountId = acc;
        t.fund = Fund.MONTHLY;
        t.date = AppClock.today();
        t.note = note.toString();
        repo.saveTxn(t);
        Account a = db.dao().account(acc);
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 81; i++) name.append('a');
        a.name = name.toString();
        repo.updateAccount(a);

        BackupManager.Export ex = BackupManager.export(ctx);
        BackupManager.verifyRoundTrip(ex.json, ex); // field by field
        BackupManager.Staged st = BackupManager.stage(ex.json);
        repo.wipeAll();
        BackupManager.apply(ctx, st);
        assertEquals(note.toString(), db.dao().txn(t.id).note);
        assertEquals(name.toString(), db.dao().account(acc).name);

        // Too long to type is refused, never shortened.
        try {
            repo.saveTxn(withNote(t.id, note + "x"));
            fail("over-long note accepted");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
    }

    private Txn withNote(long id, String note) {
        Txn t = db.dao().txn(id).copy();
        t.note = note;
        return t;
    }

    // R2: a backdated entry can't silently change a closed account's funds.
    @Test
    public void repairThatWouldChangeAClosedAccountIsRefused() {
        freeze("2026-12-01");
        long a = account("A", 0);
        long b = account("B", 0);
        FinanceConfig c = db.dao().config();
        c.lastClosedEnd = LocalDate.parse("2026-11-04");
        c.rolloverFrom = LocalDate.parse("2026-11-04");
        db.dao().putConfig(c);
        Txn salary = new Txn();
        salary.type = TxType.INCOME;
        salary.amount = 1_000 * R;
        salary.accountId = a;
        salary.fund = Fund.MONTHLY;
        salary.date = LocalDate.parse("2026-11-05");
        repo.saveTxn(salary);
        freeze("2026-12-10");
        MaintenanceRunner.run(ctx);                        // sweeps A's ₹1,000 on 4 Dec
        repo.closeAccount(a, b);                          // A's Savings ₹1,000 → B
        Txn late = new Txn();
        late.type = TxType.EXPENSE;
        late.amount = 400 * R;
        late.accountId = b;
        late.fund = Fund.MONTHLY;
        late.date = LocalDate.parse("2026-11-30");
        int before = db.dao().txnCount();
        try {
            repo.saveTxn(late);
            fail("repair changed a closed account");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
        assertEquals(before, db.dao().txnCount());          // nothing written
        Ledger l = new Ledger(db.dao().txns(), AppClock.today());
        for (Fund f : Fund.values()) assertEquals(0, l.balance(a, f));
    }

    // R6: the same confirmation twice records one instalment.
    @Test
    public void repeatedConfirmationRecordsOnce() {
        long acc = account("Bank", 10_000);
        RecurringRule r = new RecurringRule();
        r.name = "Rent";
        r.kind = TxType.EXPENSE;
        r.amount = 500 * R;
        r.accountId = acc;
        r.freq = Freq.MONTHLY;
        r.anchorDay = 1;
        r.startDate = LocalDate.parse("2026-12-01");
        r.autoPost = false;
        r.remaining = 3;
        repo.saveRule(r, true);
        LocalDate shown = db.dao().rule(r.id).nextDue;     // 1 Dec
        long rev = db.dao().rule(r.id).revision;           // the version the screen showed
        assertEquals(Repository.MarkResult.RECORDED, repo.markRule(r.id, shown, rev, 500 * R, AppClock.today()));
        assertEquals(Repository.MarkResult.ALREADY_RECORDED, repo.markRule(r.id, shown, rev, 500 * R, AppClock.today()));
        RecurringRule after = db.dao().rule(r.id);
        assertEquals(LocalDate.parse("2027-01-01"), after.nextDue);
        assertEquals(Integer.valueOf(2), after.remaining);
        int n = 0;
        for (Txn t : db.dao().txns()) if (t.recurringId != null && t.recurringId == r.id) n++;
        assertEquals(1, n);
    }

    // R4: erasing removes the log's history too.
    @Test
    public void eraseClearsTheSecurityLog() {
        long acc = account("Distinctive Name Bank", 100);
        repo.closeAccount(acc, account("Other", 0));
        repo.wipeAll();
        List<com.kshitij.accounttracker.data.entity.AuditEvent> log = db.dao().audit(100);
        assertEquals(1, log.size());
        assertEquals("erase", log.get(0).action);
        assertTrue(log.get(0).detail == null || !log.get(0).detail.contains("Distinctive"));
    }

    @Test
    public void legacyNegativeValueRestoresForReviewInsteadOfFailing() {
        String v2 = "{\"format\":2,\"app\":\"AccountTracker\",\"settings\":{\"cycleStartDay\":5},"
                + "\"accounts\":[{\"id\":1,\"name\":\"Bank\",\"type\":\"BANK\"}],\"categories\":[],"
                + "\"holdings\":[{\"id\":1,\"name\":\"MF\",\"type\":\"MUTUAL_FUND\",\"currentValue\":-200000,"
                + "\"valueUpdated\":20400}],\"budgets\":[],\"recurring\":[],"
                + "\"txns\":[{\"id\":1,\"type\":\"REDEEM\",\"amount\":1000000,\"date\":20420,\"accountId\":1,"
                + "\"fund\":\"MONTHLY\",\"holdingId\":1}]}";
        BackupManager.Staged st = BackupManager.stage(v2);
        assertTrue(st.needsReview());
        long before = db.dao().txnCount();
        assertEquals(0, before); // staging touched nothing
        BackupManager.apply(ctx, st);
        assertEquals(-200000, db.dao().valuations().get(0).value);
        assertTrue(db.dao().valuations().get(0).needsReview());
    }

    @Test
    public void wrongStructureIsRejectedWithAReason() {
        String bad = "{\"format\":3,\"app\":\"AccountTracker\",\"settings\":{\"cycleStartDay\":5},"
                + "\"accounts\":[],\"categories\":[],\"holdings\":[],\"budgets\":[],\"recurring\":[],"
                + "\"txns\":[{\"id\":1,\"type\":\"EXPENSE\",\"amount\":100,\"date\":20420,\"accountId\":9,\"fund\":\"MONTHLY\"}]}";
        try {
            BackupManager.stage(bad);
            fail("accepted an entry on a missing account");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().startsWith("Entry 1"));
        }
    }

    // ---------------------------------------------------------------- R8–R12

    // R8: a correction blocked by a closed account is stored with the payment that caused it,
    // survives restarts and restores, and is applied when the account is reopened.
    @Test
    public void blockedCorrectionIsKeptAndAppliedOnReopen() {
        freeze("2026-12-01");
        long a = account("A", 0);
        long b = account("B", 0);
        FinanceConfig c = db.dao().config();
        c.lastClosedEnd = LocalDate.parse("2026-11-04");
        c.rolloverFrom = LocalDate.parse("2026-11-04");
        db.dao().putConfig(c);
        Txn salary = new Txn();
        salary.type = TxType.INCOME;
        salary.amount = 1_000 * R;
        salary.accountId = a;
        salary.fund = Fund.MONTHLY;
        salary.date = LocalDate.parse("2026-11-05");
        repo.saveTxn(salary);
        freeze("2026-12-10");
        MaintenanceRunner.run(ctx);                        // sweeps A's ₹1,000 on 4 Dec
        assertEquals(1_000 * R, rollover(a));
        repo.closeAccount(a, b);

        RecurringRule bill = new RecurringRule();
        bill.name = "Bill";
        bill.kind = TxType.EXPENSE;
        bill.amount = 400 * R;
        bill.accountId = b;
        bill.freq = Freq.MONTHLY;
        bill.anchorDay = 30;
        bill.startDate = LocalDate.parse("2026-11-30");
        bill.autoPost = true;
        repo.saveRule(bill, true);
        MaintenanceRunner.Result res = MaintenanceRunner.run(ctx); // posts the 30 Nov bill; correction blocked
        assertEquals(1, res.posted);
        assertTrue(res.rolloverBlocked);
        LocalDate pending = LocalDate.parse("2026-11-30");
        assertEquals(pending, db.dao().config().pendingRepairFrom);
        assertEquals(1_000 * R, rollover(a));

        // Next unlock: nothing new to post, the stored day is still there.
        assertEquals(0, MaintenanceRunner.run(ctx).posted);
        assertEquals(pending, db.dao().config().pendingRepairFrom);

        // …and it survives a verified backup and restore.
        BackupManager.Export ex = BackupManager.export(ctx);
        BackupManager.verifyRoundTrip(ex.json, ex);
        BackupManager.Staged st = BackupManager.stage(ex.json);
        repo.wipeAll();
        assertNull(db.dao().config().pendingRepairFrom);
        BackupManager.apply(ctx, st);
        assertEquals(pending, db.dao().config().pendingRepairFrom);

        // Reopening A applies it at once: ₹1,000 → ₹600, the bill counted once.
        assertEquals(1, repo.reopenAccount(a).size());
        assertEquals(600 * R, rollover(a));
        assertNull(db.dao().config().pendingRepairFrom);
        int bills = 0;
        for (Txn t : db.dao().txns()) if (t.recurringId != null && t.recurringId == bill.id) bills++;
        assertEquals(1, bills);
        // A's total is zero but its funds aren't: closing again must settle each fund.
        Ledger l = new Ledger(db.dao().txns(), AppClock.today());
        assertEquals(0, l.accountTotal(a));
        assertEquals(400 * R, l.balance(a, Fund.MONTHLY));
        assertEquals(-400 * R, l.balance(a, Fund.SAVINGS));
        assertTrue(repo.closurePlan(a).needsSettlement());
        // Another unlock changes nothing.
        long id = rolloverId(a);
        MaintenanceRunner.run(ctx);
        assertEquals(600 * R, rollover(a));
        assertEquals(id, rolloverId(a));
    }

    private RecurringRule sip(long acc, long holdingId) {
        RecurringRule r = new RecurringRule();
        r.name = "SIP";
        r.kind = TxType.INVEST;
        r.amount = 2_000 * R;
        r.accountId = acc;
        r.holdingId = holdingId;
        r.freq = Freq.MONTHLY;
        r.anchorDay = 1;
        r.startDate = LocalDate.parse("2026-07-01");
        r.autoPost = true;
        r.remaining = 6;
        return r;
    }

    // R11: creating a schedule with its past payments is all or nothing.
    @Test
    public void scheduleWithPastPaymentsIsAllOrNothing() {
        long acc = account("Bank", 50_000);
        int before = db.dao().txnCount();
        RecurringRule r = sip(acc, 999_999L); // no such investment: every instalment is refused
        try {
            repo.createRuleWithPast(r, 6, AppClock.today());
            fail("schedule saved although its payments failed");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
        assertEquals(0, db.dao().rules().size());           // no schedule left behind
        assertEquals(before, db.dao().txnCount());          // no payments
        assertEquals(0, r.id);                              // the form is unchanged: a retry inserts once
        assertEquals(Integer.valueOf(6), r.remaining);      // …and doesn't count the past ones twice

        Holding h = new Holding();
        h.name = "SIP";
        repo.saveHolding(h, null, null);
        r.holdingId = h.id;
        repo.createRuleWithPast(r, 6, AppClock.today());   // 1 Jul … 1 Dec
        assertEquals(1, db.dao().rules().size());
        RecurringRule saved = db.dao().rule(r.id);
        assertEquals(LocalDate.parse("2027-01-01"), saved.nextDue);
        assertEquals(Integer.valueOf(6), saved.remaining);
        int n = 0;
        long sum = 0;
        for (Txn t : db.dao().txns()) {
            if (t.recurringId != null && t.recurringId == r.id) {
                n++;
                sum += t.amount;
            }
        }
        assertEquals(6, n);
        assertEquals(12_000 * R, sum);
        MaintenanceRunner.run(ctx);                         // nothing more is due
        int again = 0;
        for (Txn t : db.dao().txns()) if (t.recurringId != null && t.recurringId == r.id) again++;
        assertEquals(6, again);
    }

    // R12: a confirmation for a schedule edited since the screen opened writes nothing.
    @Test
    public void confirmationForAnEditedScheduleWritesNothing() {
        long sbi = account("SBI", 10_000);
        long hdfc = account("HDFC", 10_000);
        RecurringRule r = new RecurringRule();
        r.name = "Rent";
        r.kind = TxType.EXPENSE;
        r.amount = 500 * R;
        r.accountId = sbi;
        r.freq = Freq.MONTHLY;
        r.anchorDay = 20;
        r.startDate = LocalDate.parse("2026-12-20");
        r.autoPost = false;
        r.remaining = 3;
        repo.saveRule(r, true);
        RecurringRule shown = db.dao().rule(r.id);           // what the confirmation screen shows

        RecurringRule edit = db.dao().rule(r.id);            // same due date, new amount and account
        edit.amount = 1_500 * R;
        edit.accountId = hdfc;
        repo.saveRule(edit, false);
        LocalDate today = AppClock.today();
        assertEquals(Repository.MarkResult.CHANGED, repo.markRule(r.id, shown.nextDue, shown.revision, 500 * R, today));
        assertEquals(Repository.MarkResult.CHANGED, repo.skipDue(r.id, shown.nextDue, shown.revision));
        assertEquals(Repository.MarkResult.CHANGED, repo.answerNotYet(r.id, shown.nextDue, shown.revision));
        for (Txn t : db.dao().txns()) assertTrue(t.recurringId == null || t.recurringId != r.id);
        assertEquals(Integer.valueOf(3), db.dao().rule(r.id).remaining);

        // The refreshed screen confirms once; a repeat records nothing more.
        RecurringRule fresh = db.dao().rule(r.id);
        assertEquals(Repository.MarkResult.RECORDED, repo.markRule(r.id, fresh.nextDue, fresh.revision, 1_500 * R, today));
        assertEquals(Repository.MarkResult.ALREADY_RECORDED, repo.markRule(r.id, fresh.nextDue, fresh.revision, 1_500 * R, today));
        assertEquals(Integer.valueOf(2), db.dao().rule(r.id).remaining);
        int n = 0;
        for (Txn t : db.dao().txns()) {
            if (t.recurringId != null && t.recurringId == r.id) {
                n++;
                assertEquals(hdfc, t.accountId);
            }
        }
        assertEquals(1, n);

        // An edit screen opened before that payment can't overwrite the newer progress.
        try {
            repo.saveRule(edit, false);
            fail("stale edit overwrote the schedule");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
        assertEquals(LocalDate.parse("2027-01-20"), db.dao().rule(r.id).nextDue);

        // Paused: an old screen's answer is refused too.
        RecurringRule paused = db.dao().rule(r.id);
        paused.active = false;
        repo.saveRule(paused, false);
        assertEquals(Repository.MarkResult.MISSING, repo.markRule(r.id, paused.nextDue, fresh.revision + 1, 1_500 * R, today));
    }

    // R10: a full withdrawal records a zero value with it; deleting the withdrawal removes only that.
    @Test
    public void fullWithdrawalSetsZeroValueAndUndoRestoresIt() {
        long acc = account("Bank", 0);
        Holding h = new Holding();
        h.name = "MF";
        repo.saveHolding(h, null, null);
        Txn buy = new Txn();
        buy.type = TxType.INVEST;
        buy.amount = 8_000 * R;
        buy.accountId = acc;
        buy.fund = Fund.SAVINGS;
        buy.holdingId = h.id;
        buy.date = LocalDate.parse("2026-01-10");
        repo.saveTxn(buy);
        repo.addValuation(h.id, LocalDate.parse("2026-02-01"), 8_000 * R, null);
        Txn sell = buy.copy();
        sell.id = 0;
        sell.type = TxType.REDEEM;
        sell.amount = 10_000 * R;
        sell.date = LocalDate.parse("2026-06-01");
        repo.saveTxn(sell, Repository.AfterWithdrawal.all());

        Snapshot s = Snapshot.load(ctx);
        Snapshot.HoldingStats hs = s.holdingStats(s.holdingById.get(h.id));
        assertEquals(0, hs.value);
        assertEquals(2_000 * R, hs.gain());
        assertEquals(2, db.dao().valuations().size());      // the earlier value stays in history
        assertEquals(2_000 * R, total(acc));                // cash: −8,000 + 10,000, once

        repo.deleteTxn(sell.id);                            // undo
        assertEquals(1, db.dao().valuations().size());
        s = Snapshot.load(ctx);
        assertEquals(8_000 * R, s.holdingStats(s.holdingById.get(h.id)).value);

        // Without "what's left", a profitable withdrawal is unknown, never negative.
        sell.id = 0;
        repo.saveTxn(sell, Repository.AfterWithdrawal.partial(null));
        s = Snapshot.load(ctx);
        hs = s.holdingStats(s.holdingById.get(h.id));
        assertTrue(hs.unknown);
        assertEquals(0, hs.value);
    }

    // ---------------------------------------------------------------- R14–R16

    /** The R8 situation: A's ₹1,000 move should become ₹600, but A is closed. Returns {a, b}. */
    private long[] blockedCorrection() {
        freeze("2026-12-01");
        long a = account("A", 0);
        long b = account("B", 0);
        FinanceConfig c = db.dao().config();
        c.lastClosedEnd = LocalDate.parse("2026-11-04");
        c.rolloverFrom = LocalDate.parse("2026-11-04");
        db.dao().putConfig(c);
        Txn salary = new Txn();
        salary.type = TxType.INCOME;
        salary.amount = 1_000 * R;
        salary.accountId = a;
        salary.fund = Fund.MONTHLY;
        salary.date = LocalDate.parse("2026-11-05");
        repo.saveTxn(salary);
        freeze("2026-12-10");
        MaintenanceRunner.run(ctx);
        repo.closeAccount(a, b);
        RecurringRule bill = new RecurringRule();
        bill.name = "Bill";
        bill.kind = TxType.EXPENSE;
        bill.amount = 400 * R;
        bill.accountId = b;
        bill.freq = Freq.MONTHLY;
        bill.anchorDay = 30;
        bill.startDate = LocalDate.parse("2026-11-30");
        bill.autoPost = true;
        repo.saveRule(bill, true);
        assertTrue(MaintenanceRunner.run(ctx).rolloverBlocked);
        assertEquals(LocalDate.parse("2026-11-30"), db.dao().config().pendingRepairFrom);
        return new long[]{a, b};
    }

    private void assertSettingsRefused(int day, boolean salaryDriven, String rollover) {
        FinanceConfig before = db.dao().config();
        try {
            repo.setCycleSettings(day, salaryDriven, rollover);
            fail("settings changed while a correction was blocked");
        } catch (TxnValidator.Problem expected) {
            assertTrue(expected.getMessage().contains("change A,"));
        }
        FinanceConfig after = db.dao().config();
        assertEquals(before.cycleStartDay, after.cycleStartDay);
        assertEquals(before.salaryDriven, after.salaryDriven);
        assertEquals(before.rollover, after.rollover);
        assertEquals(before.lastClosedEnd, after.lastClosedEnd);
        assertEquals(before.rolloverFrom, after.rolloverFrom);
        assertEquals(before.pendingRepairFrom, after.pendingRepairFrom);
        assertEquals(before.revision, after.revision);
    }

    // R14: a settings change never discards a waiting correction.
    @Test
    public void settingsChangeWaitsForABlockedCorrection() {
        long a = blockedCorrection()[0];
        FinanceConfig cfg = db.dao().config();
        assertSettingsRefused(1, cfg.salaryDriven, cfg.rollover);                       // payday
        assertSettingsRefused(cfg.cycleStartDay, !cfg.salaryDriven, cfg.rollover);      // salary-driven mode
        assertSettingsRefused(cfg.cycleStartDay, cfg.salaryDriven, FinanceConfig.ROLLOVER_CARRY); // rollover mode
        assertEquals(1_000 * R, rollover(a));                                            // move untouched

        MaintenanceRunner.run(ctx);                                                      // "restart" while blocked
        assertEquals(LocalDate.parse("2026-11-30"), db.dao().config().pendingRepairFrom);

        repo.reopenAccount(a);                                                           // one net ₹600 move
        assertEquals(600 * R, rollover(a));
        repo.setCycleSettings(1, cfg.salaryDriven, cfg.rollover);                        // now allowed
        FinanceConfig now = db.dao().config();
        assertEquals(1, now.cycleStartDay);
        assertNull(now.pendingRepairFrom);
        assertEquals(600 * R, rollover(a));                                              // kept as corrected
    }

    private Snapshot.HoldingStats stats(long holdingId) {
        Snapshot s = Snapshot.load(ctx);
        return s.holdingStats(s.holdingById.get(holdingId));
    }

    private Txn flow(long acc, long holdingId, TxType type, long rupees, String date) {
        Txn t = new Txn();
        t.type = type;
        t.amount = rupees * R;
        t.accountId = acc;
        t.fund = Fund.SAVINGS;
        t.holdingId = holdingId;
        t.date = LocalDate.parse(date);
        return t;
    }

    private void backupAndRestore() {
        BackupManager.Export ex = BackupManager.export(ctx);
        BackupManager.verifyRoundTrip(ex.json, ex);
        BackupManager.Staged st = BackupManager.stage(ex.json);
        repo.wipeAll();
        BackupManager.apply(ctx, st);
    }

    // R15: "only part, I don't know what's left" stays unknown (not ₹0) until a value is entered.
    @Test
    public void unknownRemainderIsKeptAndClearedByAValue() {
        long acc = account("Bank", 0);
        Holding h = new Holding();
        h.name = "MF";
        repo.saveHolding(h, null, null);
        repo.saveTxn(flow(acc, h.id, TxType.INVEST, 8_000, "2026-01-10"));
        Txn sell = flow(acc, h.id, TxType.REDEEM, 10_000, "2026-06-01");
        repo.saveTxn(sell, Repository.AfterWithdrawal.partial(null));
        assertEquals(2_000 * R, total(acc));                     // cash +₹10,000, once
        Snapshot.HoldingStats hs = stats(h.id);
        assertTrue(hs.unknown);
        assertEquals(LocalDate.parse("2026-06-01"), hs.unknownSince);
        assertTrue(db.dao().valuations().get(0).isUnknownMarker());

        backupAndRestore();                                      // the answer survives a restore
        assertTrue(stats(h.id).unknown);

        repo.addValuation(h.id, AppClock.today(), 5_000 * R, null);
        hs = stats(h.id);
        assertTrue(!hs.unknown);
        assertEquals(5_000 * R, hs.value);
        backupAndRestore();
        assertEquals(5_000 * R, stats(h.id).value);

        repo.deleteTxn(sell.id);                                 // undo removes only its marker
        assertEquals(1, db.dao().valuations().size());
    }

    // R16–R18: a same-day purchase after a full exit is counted, in the position you chose.
    @Test
    public void sameDayOrderIsStoredAndSurvivesRestore() {
        long acc = account("Bank", 0);
        Holding h = new Holding();
        h.name = "MF";
        repo.saveHolding(h, null, null);
        repo.saveTxn(flow(acc, h.id, TxType.INVEST, 8_000, "2026-01-10"));
        // Entered out of order: the 3 PM purchase first, then the 11 AM full exit, placed first.
        Txn reinvest = flow(acc, h.id, TxType.INVEST, 3_000, "2026-06-01");
        repo.saveTxn(reinvest);
        Txn exit = flow(acc, h.id, TxType.REDEEM, 10_000, "2026-06-01");
        repo.saveTxn(exit, Repository.AfterWithdrawal.all(), new Repository.Placement(ids(reinvest.id), 0));
        assertTrue(db.dao().txn(exit.id).daySeq < db.dao().txn(reinvest.id).daySeq);
        Snapshot.HoldingStats hs = stats(h.id);
        assertEquals(3_000 * R, hs.value);
        assertEquals(2_000 * R, hs.gain());

        backupAndRestore();
        assertEquals(3_000 * R, stats(h.id).value);

        // Moving the purchase to the next day keeps it after the exit; the exit's day is unchanged.
        Txn moved = db.dao().txn(reinvest.id).copy();
        moved.date = LocalDate.parse("2026-06-02");
        repo.saveTxn(moved);
        assertEquals(3_000 * R, stats(h.id).value);
    }

    private static List<Long> ids(long... v) {
        List<Long> out = new java.util.ArrayList<>();
        for (long x : v) out.add(x);
        return out;
    }

    /** Effective order of an investment's entries on a day, as ids. */
    private List<Long> dayOrder(long holdingId, String date) {
        List<Txn> d = db.dao().holdingFlowsOn(holdingId, LocalDate.parse(date));
        d.sort(Txn.DAY_ORDER);
        List<Long> out = new java.util.ArrayList<>();
        for (Txn t : d) out.add(t.id);
        return out;
    }

    // R17: both purchases entered first; the withdrawal placed between them. R18: a second
    // withdrawal added and undone restores the value without changing anyone else's position.
    @Test
    public void withdrawalBetweenPurchasesAndUndo() {
        long acc = account("Bank", 0);
        Holding h = new Holding();
        h.name = "MF";
        repo.saveHolding(h, null, null);
        repo.saveTxn(flow(acc, h.id, TxType.INVEST, 8_000, "2026-01-10"));
        Txn morning = flow(acc, h.id, TxType.INVEST, 1_000, "2026-06-01");
        repo.saveTxn(morning);
        Txn afternoon = flow(acc, h.id, TxType.INVEST, 3_000, "2026-06-01");
        repo.saveTxn(afternoon);
        Txn noon = flow(acc, h.id, TxType.REDEEM, 10_000, "2026-06-01");
        repo.saveTxn(noon, Repository.AfterWithdrawal.all(), new Repository.Placement(ids(morning.id, afternoon.id), 1));
        assertEquals(ids(morning.id, noon.id, afternoon.id), dayOrder(h.id, "2026-06-01"));
        assertEquals(3_000 * R, stats(h.id).value);
        assertEquals(1_000 * R, stats(h.id).gain());
        long cash = total(acc);

        // A choice made on an out-of-date list is refused, and nothing is written.
        Txn stale = flow(acc, h.id, TxType.REDEEM, 500, "2026-06-01");
        int before = db.dao().txnCount();
        try {
            repo.saveTxn(stale, Repository.AfterWithdrawal.partial(2_500 * R), new Repository.Placement(ids(morning.id, afternoon.id), 2));
            fail("stale order accepted");
        } catch (TxnValidator.Problem expected) {
            // ok
        }
        assertEquals(before, db.dao().txnCount());
        assertEquals(0, stale.id);

        // Second withdrawal, last that day, with ₹2,500 left.
        Txn second = flow(acc, h.id, TxType.REDEEM, 500, "2026-06-01");
        repo.saveTxn(second, Repository.AfterWithdrawal.partial(2_500 * R),
                new Repository.Placement(ids(morning.id, noon.id, afternoon.id), 3));
        assertEquals(2_500 * R, stats(h.id).value);
        List<Long> withSecond = dayOrder(h.id, "2026-06-01");

        repo.deleteTxn(second.id);                                      // undo
        assertEquals(ids(morning.id, noon.id, afternoon.id), dayOrder(h.id, "2026-06-01"));
        assertEquals(3_000 * R, stats(h.id).value);
        assertEquals(cash, total(acc));
        assertEquals(1, db.dao().valuations().size());                  // the first exit's value
        assertEquals(4, withSecond.size());

        // Moving the noon withdrawal to another day keeps the others' order on both days.
        Txn movedNoon = db.dao().txn(noon.id).copy();
        movedNoon.date = LocalDate.parse("2026-06-03");
        repo.saveTxn(movedNoon, null, null);
        assertEquals(ids(morning.id, afternoon.id), dayOrder(h.id, "2026-06-01"));
        assertEquals(ids(noon.id), dayOrder(h.id, "2026-06-03"));
        // Its value moved with it: everything up to 3 June is inside it.
        assertEquals(0, stats(h.id).value);

        backupAndRestore();                                             // order kept exactly
        assertEquals(ids(morning.id, afternoon.id), dayOrder(h.id, "2026-06-01"));
        assertEquals(0, stats(h.id).value);
    }

    // R19: once a withdrawal exhausts the estimate, a later deposit can't make it known again.
    @Test
    public void depositAfterAnExhaustedEstimateStaysUnknown() {
        long acc = account("Bank", 0);
        Holding h = new Holding();
        h.name = "MF";
        repo.saveHolding(h, null, null);
        repo.saveTxn(flow(acc, h.id, TxType.INVEST, 8_000, "2026-01-10"));
        repo.addValuation(h.id, LocalDate.parse("2026-02-01"), 8_000 * R, null);
        repo.saveTxn(flow(acc, h.id, TxType.REDEEM, 10_000, "2026-06-01"), Repository.AfterWithdrawal.partial(null));
        repo.saveTxn(flow(acc, h.id, TxType.INVEST, 3_000, "2026-06-02"));
        Snapshot.HoldingStats hs = stats(h.id);
        assertTrue(hs.unknown);
        assertEquals(-1_000 * R, total(acc));                            // cash still recorded
        repo.addValuation(h.id, LocalDate.parse("2026-06-10"), 8_000 * R, null);
        hs = stats(h.id);
        assertTrue(!hs.unknown);
        assertEquals(8_000 * R, hs.value);
    }

    // R20: "only part, I don't know" for a withdrawal equal to the last value is unknown, not ₹0;
    // it survives a restore, and deleting the withdrawal brings back the ₹8,000.
    @Test
    public void partialUnknownEqualToTheLastValueStaysUnknown() {
        long acc = account("Bank", 0);
        Holding h = new Holding();
        h.name = "MF";
        repo.saveHolding(h, null, null);
        repo.saveTxn(flow(acc, h.id, TxType.INVEST, 8_000, "2026-01-10"));
        repo.addValuation(h.id, LocalDate.parse("2026-02-01"), 8_000 * R, null);
        Txn part = flow(acc, h.id, TxType.REDEEM, 8_000, "2026-06-01");
        repo.saveTxn(part, Repository.AfterWithdrawal.partial(null));
        assertTrue(stats(h.id).unknown);
        assertEquals(0, total(acc));                                     // cash: −8,000 + 8,000, once

        backupAndRestore();
        assertTrue(stats(h.id).unknown);                                 // the marker is kept

        repo.deleteTxn(part.id);                                         // undo
        Snapshot.HoldingStats hs = stats(h.id);
        assertTrue(!hs.unknown);
        assertEquals(8_000 * R, hs.value);
        assertEquals(1, db.dao().valuations().size());
    }
}
