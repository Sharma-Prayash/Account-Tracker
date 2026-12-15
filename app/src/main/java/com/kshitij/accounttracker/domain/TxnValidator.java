package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.util.AbstractMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The single set of rules every ledger write must satisfy: the editor, scheduled posting, loans,
 * account closure and backup restore all go through here (inside the same database transaction
 * as the write), so no entry point can create an entry the others would reject.
 *
 * <p>Pure Java: no Android, no database. The caller supplies {@link Refs} for lookups and the
 * rows needed for the held-money check.
 */
public final class TxnValidator {
    /** Largest absolute amount accepted anywhere (also the backup limit). */
    public static final long MAX_ABS_AMOUNT = 1_000_000_000_000_000L;
    public static final LocalDate MIN_DATE = LocalDate.of(1900, 1, 1);
    public static final LocalDate MAX_DATE = LocalDate.of(2200, 12, 31);
    /**
     * Text limits, enforced when you type AND when a backup is read (which refuses, never
     * shortens), so a backup can always hold exactly what the app holds.
     */
    public static final int MAX_NOTE = 2000;
    public static final int MAX_NAME = 200;
    public static final int MAX_EMOJI = 32;

    /** @throws Problem if {@code value} is longer than {@code max} characters */
    public static void checkLength(String value, int max, String what) {
        if (value != null && value.length() > max) {
            throw new Problem(Problem.ENTRY, what + " is too long: at most " + max + " characters.");
        }
    }

    private TxnValidator() {}

    /** A rejected write. {@link #field} names the form field it concerns. */
    public static final class Problem extends IllegalArgumentException {
        public static final String AMOUNT = "amount";
        public static final String DATE = "date";
        public static final String ACCOUNT = "account";
        public static final String TO_ACCOUNT = "toAccount";
        public static final String FUND = "fund";
        public static final String PERSON = "person";
        public static final String LOAN = "loan";
        public static final String HOLDING = "holding";
        public static final String ENTRY = "entry";
        /** R17: an investment entry's same-day order was chosen from a list that has since changed. */
        public static final String ORDER = "order";

        public final String field;

        public Problem(String field, String message) {
            super(message);
            this.field = field;
        }
    }

    /** Lookups the rules need. */
    public interface Refs {
        boolean accountExists(long id);

        /** The day the account was closed, or null while it's open (or doesn't exist). */
        LocalDate accountClosedOn(long id);

        boolean personExists(long id);

        /** The person a loan belongs to, or null if the loan doesn't exist. */
        Long loanPerson(long loanId);

        boolean holdingExists(long id);

        String accountName(long id);

        String personName(long id);
    }

    // ------------------------------------------------------------------ one entry

    /**
     * Checks one entry on its own. {@code before} is the stored version when editing (null for a
     * new entry). An entry may stay on a closed account, but can't be added to or moved onto one.
     */
    public static void checkShape(Txn before, Txn after, Refs r) {
        checkShape(before, after, r, false);
    }

    /**
     * @param history true when validating stored history (restore): closed accounts are allowed,
     *                since old entries legitimately sit on accounts closed later.
     */
    public static void checkShape(Txn before, Txn after, Refs r, boolean history) {
        if (after == null) throw new Problem(Problem.ENTRY, "Nothing to save");
        if (after.type == null) throw new Problem(Problem.ENTRY, "The entry has no type");
        if (after.fund == null) throw new Problem(Problem.FUND, "The entry has no fund");
        // Amount
        if (after.type == TxType.ADJUST) {
            if (after.amount == 0) throw new Problem(Problem.AMOUNT, "An adjustment can't be zero");
        } else if (after.amount <= 0) {
            throw new Problem(Problem.AMOUNT, "Amount must be more than zero");
        }
        if (after.amount == Long.MIN_VALUE || Math.abs(after.amount) > MAX_ABS_AMOUNT) throw new Problem(Problem.AMOUNT, "Amount is too large");
        checkLength(after.note, MAX_NOTE, "The note");
        // Date
        if (after.date == null) throw new Problem(Problem.DATE, "Pick a date");
        if (after.date.isBefore(MIN_DATE) || after.date.isAfter(MAX_DATE)) {
            throw new Problem(Problem.DATE, "That date is out of range");
        }
        // Account
        if (!r.accountExists(after.accountId)) throw new Problem(Problem.ACCOUNT, "Pick an account");
        boolean accountChanged = before == null || before.accountId != after.accountId;
        if (!history && accountChanged && r.accountClosedOn(after.accountId) != null) {
            throw new Problem(Problem.ACCOUNT, r.accountName(after.accountId) + " is closed. Reopen it or pick another account.");
        }
        // Fund
        boolean heldOnly = after.type == TxType.HOLD_IN || after.type == TxType.HOLD_OUT;
        if (heldOnly && after.fund != Fund.HELD) {
            throw new Problem(Problem.FUND, "Money held for someone must use the Others' money fund");
        }
        if (!heldOnly && !after.fund.isMine()) {
            throw new Problem(Problem.FUND, "Pick one of your own funds (Monthly, Savings or Invest reserve)");
        }
        // Transfer
        if (after.type == TxType.TRANSFER) {
            if (after.toAccountId == null) throw new Problem(Problem.TO_ACCOUNT, "Pick where the money goes");
            if (!r.accountExists(after.toAccountId)) throw new Problem(Problem.TO_ACCOUNT, "Pick where the money goes");
            boolean toChanged = before == null || before.toAccountId == null || !before.toAccountId.equals(after.toAccountId);
            if (!history && toChanged && r.accountClosedOn(after.toAccountId) != null) {
                throw new Problem(Problem.TO_ACCOUNT, r.accountName(after.toAccountId) + " is closed. Pick another account.");
            }
            Fund to = after.toFund != null ? after.toFund : Fund.MONTHLY;
            if (!to.isMine()) throw new Problem(Problem.FUND, "Transfers go into one of your own funds");
            if (after.toAccountId == after.accountId && to == after.fund) {
                throw new Problem(Problem.TO_ACCOUNT, "Choose a different account or fund");
            }
        } else if (after.toAccountId != null) {
            throw new Problem(Problem.TO_ACCOUNT, "Only transfers have a destination account");
        }
        // Investment
        if (after.type == TxType.INVEST || after.type == TxType.REDEEM) {
            if (after.holdingId == null || !r.holdingExists(after.holdingId)) {
                throw new Problem(Problem.HOLDING, "Pick an investment");
            }
        }
        // People
        if (after.type.isLending()) {
            if (after.loanId == null) throw new Problem(Problem.LOAN, "Pick the loan");
            Long owner = r.loanPerson(after.loanId);
            if (owner == null) throw new Problem(Problem.LOAN, "That loan no longer exists");
            if (after.personId == null || !after.personId.equals(owner)) {
                throw new Problem(Problem.LOAN, "The loan belongs to someone else");
            }
        }
        if (after.type.isHolding() || after.type.isLending()) {
            if (after.personId == null || !r.personExists(after.personId)) {
                throw new Problem(Problem.PERSON, "Pick whose money it is");
            }
        } else if (after.personId != null || after.loanId != null) {
            throw new Problem(Problem.PERSON, "Only loan and others'-money entries name a person");
        }
    }

    // ------------------------------------------------------------------ others' money

    /** Signed effect of an entry on the money you hold for its person (in its account). */
    public static long heldEffect(Txn t) {
        switch (t.type) {
            case HOLD_IN:
            case HOLD_MARK:
                return t.amount;
            case HOLD_OUT:
            case HOLD_RELEASE:
                return -t.amount;
            default:
                return 0;
        }
    }

    private static String key(long personId, long accountId) {
        return personId + ":" + accountId;
    }

    /**
     * Money held per (person, account) over all the given entries, keyed "person:account".
     * Order-independent: the invariant is on totals, so the order rows arrive in (e.g. in a
     * backup) can never cause a false rejection.
     */
    public static Map<String, Long> heldByPair(Iterable<Txn> rows) {
        Map<String, Long> out = new HashMap<>();
        for (Txn t : rows) {
            long e = heldEffect(t);
            if (e == 0 || t.personId == null) continue;
            String k = key(t.personId, t.accountId);
            Long cur = out.get(k);
            out.put(k, (cur == null ? 0 : cur) + e);
        }
        return out;
    }

    /**
     * Replacing {@code before} by {@code after} (either may be null: create / delete) must never
     * leave a person's money in an account below zero ON ANY DAY, including future days. Both
     * affected (person, account) pairs are checked, with the old entry removed before its
     * replacement is applied.
     *
     * <p>Balances are checked chronologically: entries are grouped by date and the balance at the
     * END of each day must be ≥ 0. So money dated tomorrow can't fund a payout today, and moving
     * a receipt later than a payout is rejected. Same-day ordering: everything dated the same day
     * counts together (a receipt and a payout on one day net off), since entries carry no time.
     *
     * @param rows every stored entry of the person(s) involved (other rows are ignored)
     */
    public static void checkHeld(Iterable<Txn> rows, Txn before, Txn after, Refs r) {
        long beforeId = before != null ? before.id : Long.MIN_VALUE;
        String beforeKey = before != null && before.personId != null && heldEffect(before) != 0
                ? key(before.personId, before.accountId) : null;
        String afterKey = after != null && after.personId != null && heldEffect(after) != 0
                ? key(after.personId, after.accountId) : null;
        if (beforeKey == null && afterKey == null) return;

        TreeMap<LocalDate, Long> beforeDays = new TreeMap<>();
        TreeMap<LocalDate, Long> afterDays = new TreeMap<>();
        for (Txn t : rows) {
            if (t.id == beforeId || t.personId == null) continue;
            long e = heldEffect(t);
            if (e == 0) continue;
            String k = key(t.personId, t.accountId);
            if (k.equals(beforeKey)) addDay(beforeDays, t.date, e);
            if (k.equals(afterKey)) addDay(afterDays, t.date, e);
        }
        if (afterKey != null) {
            long before0 = closingOn(afterDays, after.date); // held at the end of that day, without this entry
            addDay(afterDays, after.date, heldEffect(after));
            Map.Entry<LocalDate, Long> low = firstNegative(afterDays);
            if (low != null) {
                if (heldEffect(after) < 0 && low.getKey().equals(after.date)) {
                    throw new Problem(Problem.AMOUNT, "On " + after.date + " you hold only " + Money.formatRaw(Math.max(0, before0))
                            + " of " + r.personName(after.personId) + "'s money in " + r.accountName(after.accountId)
                            + ". Money dated later doesn't count yet.");
                }
                throw paidOut(r, after.personId, after.accountId, low.getValue(), low.getKey());
            }
            if (afterKey.equals(beforeKey)) return; // same pair: the combined result is fine
        }
        if (beforeKey != null) {
            Map.Entry<LocalDate, Long> low = firstNegative(beforeDays);
            if (low != null) throw paidOut(r, before.personId, before.accountId, low.getValue(), low.getKey());
        }
    }

    private static void addDay(TreeMap<LocalDate, Long> days, LocalDate d, long e) {
        Long cur = days.get(d);
        days.put(d, (cur == null ? 0 : cur) + e);
    }

    /** Balance at the end of {@code d}. */
    private static long closingOn(TreeMap<LocalDate, Long> days, LocalDate d) {
        long sum = 0;
        for (Map.Entry<LocalDate, Long> e : days.headMap(d, true).entrySet()) sum += e.getValue();
        return sum;
    }

    /** The first day whose closing balance is below zero (with that balance), or null. */
    private static Map.Entry<LocalDate, Long> firstNegative(TreeMap<LocalDate, Long> days) {
        long run = 0;
        for (Map.Entry<LocalDate, Long> e : days.entrySet()) {
            run += e.getValue();
            if (run < 0) return new AbstractMap.SimpleImmutableEntry<>(e.getKey(), run);
        }
        return null;
    }

    private static Problem paidOut(Refs r, long personId, long accountId, long wouldLeave, LocalDate on) {
        return new Problem(Problem.AMOUNT, "This would leave " + Money.formatRaw(wouldLeave) + " of " + r.personName(personId)
                + "'s money in " + r.accountName(accountId) + " on " + on + ": more would be paid out than received by then. "
                + "Edit or delete the payout first, or date the receipt earlier.");
    }

    /**
     * Pairs whose held balance goes below zero on some day (the first such closing balance), for a
     * whole history (restore / upgrade review). Independent of the order rows are listed in.
     */
    public static Map<String, Long> negativeHeld(List<Txn> rows) {
        Map<String, TreeMap<LocalDate, Long>> byPair = new HashMap<>();
        for (Txn t : rows) {
            long e = heldEffect(t);
            if (e == 0 || t.personId == null) continue;
            String k = key(t.personId, t.accountId);
            TreeMap<LocalDate, Long> days = byPair.get(k);
            if (days == null) {
                days = new TreeMap<>();
                byPair.put(k, days);
            }
            addDay(days, t.date, e);
        }
        Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, TreeMap<LocalDate, Long>> e : byPair.entrySet()) {
            Map.Entry<LocalDate, Long> low = firstNegative(e.getValue());
            if (low != null) out.put(e.getKey(), low.getValue());
        }
        return out;
    }
}
