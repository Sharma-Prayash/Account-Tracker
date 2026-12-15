package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Value and cost of one investment, kept strictly apart:
 * <ul>
 *   <li><b>Cost</b> is rebuilt from money flows (INVEST in, REDEEM out, plus what was invested
 *       before the app). Editing or deleting a flow changes only the cost.</li>
 *   <li><b>Value</b> comes from the latest valuation on or before the day asked about. Flows after
 *       it are added on top and the result is labelled an estimate until a newer one is entered.</li>
 * </ul>
 * Without any valuation, the value is an interest-based estimate (RD/FD/PPF with a rate) or
 * simply invested minus withdrawn.
 *
 * <p><b>Two kinds of valuation (R16).</b>
 * <ul>
 *   <li>An <b>explicit</b> value ("Update current value") is an END-OF-DAY value: it covers every
 *       flow dated on or before its date. Against a withdrawal's value on the same day, the one
 *       entered later counts (an explicit value typed in before a same-day exit doesn't outlive it;
 *       one added afterwards supersedes it). With equal entry times the explicit one ranks last.</li>
 *   <li>A value entered <b>with a withdrawal</b> ("what's left", linked by {@link Mark#txnId}) is a
 *       snapshot right AFTER that withdrawal. On its day it covers the withdrawal itself and the
 *       flows that happened before it; flows after it are added on top. Within a day the order is
 *       your explicit answer when you gave one ({@link Txn#FLAG_BEFORE_SAME_DAY_VALUE} /
 *       {@link Txn#FLAG_AFTER_SAME_DAY_VALUE}), otherwise the order the entries were made. Both are
 *       stored with the entries, so edits, undo and restores keep the same order.</li>
 * </ul>
 *
 * <p><b>Unknown values (R10, R15).</b> The value is reported as {@link Result#unknown} (never as a
 * number, never silently as zero) when
 * <ul>
 *   <li>the last value minus later withdrawals is below zero (it gained by an unknown amount), or</li>
 *   <li>you withdrew part of it and said you don't know what's left ({@link Mark#unknown}), and no
 *       earlier value or interest estimate gives a sound estimate. A later value clears it.</li>
 * </ul>
 */
public final class HoldingValue {
    private HoldingValue() {}

    /** A dated valuation (see {@code data.entity.Valuation}). */
    public static final class Mark {
        public final long id;
        public final LocalDate date;
        public final long value;
        /** The withdrawal this value was entered with, or null for an explicit end-of-day value. */
        public final Long txnId;
        /** "Only part was withdrawn, and I don't know what's left": a marker, not a value. */
        public final boolean unknown;
        /** When it was entered (epoch ms): orders an explicit value against a same-day withdrawal's. */
        public final long createdAt;

        /** An explicit end-of-day value. */
        public Mark(long id, LocalDate date, long value) {
            this(id, date, value, null, false, 0);
        }

        public Mark(long id, LocalDate date, long value, Long txnId, boolean unknown) {
            this(id, date, value, txnId, unknown, 0);
        }

        public Mark(long id, LocalDate date, long value, Long txnId, boolean unknown, long createdAt) {
            this.id = id;
            this.date = date;
            this.value = value;
            this.txnId = txnId;
            this.unknown = unknown;
            this.createdAt = createdAt;
        }

        boolean linked() {
            return txnId != null;
        }
    }

    public static final class Result {
        public long invested;
        public long redeemed;
        public long value;
        /** The valuation the value is based on, or null. */
        public Mark mark;
        /** Net money added (+) or withdrawn (−) after the valuation, included in {@link #value}. */
        public long flowsAfterMark;
        /** True when {@link #value} isn't a value you entered for today (flows since, or interest-based). */
        public boolean estimate;
        public boolean interestBased;
        /**
         * The value can't be worked out. {@link #value} is then 0 and must not be shown or added up
         * as a value; ask for one.
         */
        public boolean unknown;
        /** When {@link #unknown} because of a partial withdrawal with no known remainder: its day. */
        public LocalDate unknownSince;

        public long gain() {
            return value + redeemed - invested;
        }

        public double gainPct() {
            return invested <= 0 ? 0 : (gain() * 100.0) / invested;
        }
    }

    /** Lookups for ordering same-day events: flows by id, withdrawal-linked values by withdrawal. */
    static final class Day {
        final Map<Long, Txn> flowById = new HashMap<>();
        final Map<Long, Mark> markByTxn = new HashMap<>();

        Day(List<Txn> flows, List<Mark> marks) {
            if (flows != null) for (Txn t : flows) flowById.put(t.id, t);
            if (marks != null) for (Mark m : marks) if (m.linked()) markByTxn.put(m.txnId, m);
        }
    }

    /** Does a flow on the mark's day happen before it (so the mark already includes it)? */
    static boolean coveredBy(Txn t, Mark m, Day day) {
        if (t.date.isBefore(m.date)) return true;
        if (t.date.isAfter(m.date)) return false;
        if (!m.linked()) return true;                       // end of day: covers the whole day
        if (t.id == m.txnId) return true;                   // the withdrawal it was entered with
        // Another withdrawal with its own value that day: whichever of the two values comes later.
        Mark own = day.markByTxn.get(t.id);
        if (own != null && own.date.equals(m.date)) return later(m, own, day);
        if (t.has(Txn.FLAG_BEFORE_SAME_DAY_VALUE)) return true;
        if (t.has(Txn.FLAG_AFTER_SAME_DAY_VALUE)) return false;
        return t.id < m.txnId;                              // no answer: the order they were entered
    }

    /**
     * True if {@code a} comes after {@code b}. Later date first. Same day: explicit vs a
     * withdrawal's value by entry time (ties: explicit last); two withdrawals' values by your
     * before/after answer, else entry order; two explicit values by entry order.
     */
    static boolean later(Mark a, Mark b, Day day) {
        if (!a.date.equals(b.date)) return a.date.isAfter(b.date);
        if (a.linked() != b.linked()) {
            Mark explicit = a.linked() ? b : a;
            Mark linked = a.linked() ? a : b;
            boolean explicitLast = explicit.createdAt >= linked.createdAt;
            return (a == explicit) == explicitLast;
        }
        if (a.linked() && !a.txnId.equals(b.txnId)) {
            Txn wa = day.flowById.get(a.txnId);
            Txn wb = day.flowById.get(b.txnId);
            if (wa != null && wb != null) {
                // An answer was stored on the other withdrawal relative to this one (R16).
                boolean aAfter = wa.has(Txn.FLAG_AFTER_SAME_DAY_VALUE) || wb.has(Txn.FLAG_BEFORE_SAME_DAY_VALUE);
                boolean bAfter = wb.has(Txn.FLAG_AFTER_SAME_DAY_VALUE) || wa.has(Txn.FLAG_BEFORE_SAME_DAY_VALUE);
                if (aAfter != bAfter) return aAfter;
            }
            return a.txnId > b.txnId;
        }
        return a.id > b.id;
    }

    private static Mark latest(List<Mark> marks, LocalDate asOf, boolean knownOnly, Day day) {
        Mark best = null;
        if (marks == null) return null;
        for (Mark m : marks) {
            if (m.date.isAfter(asOf) || (knownOnly && m.unknown)) continue;
            if (best == null || later(m, best, day)) best = m;
        }
        return best;
    }

    /**
     * @param openingInvested  invested before the app (counts as cost from the start)
     * @param flows            this holding's INVEST / REDEEM entries (any order, any dates)
     * @param marks            this holding's valuations (any order)
     * @param asOf             the day to value it on; later flows and valuations are ignored
     * @param interestEstimate value from the interest rate when there's no valuation, or null
     */
    public static Result compute(long openingInvested, List<Txn> flows, List<Mark> marks, LocalDate asOf, Long interestEstimate) {
        Result r = new Result();
        r.invested = openingInvested;
        for (Txn t : flows) {
            if (t.date.isAfter(asOf)) continue;
            if (t.type == TxType.INVEST) r.invested += t.amount;
            else if (t.type == TxType.REDEEM) r.redeemed += t.amount;
        }
        Day day = new Day(flows, marks);
        Mark top = latest(marks, asOf, false, day);
        if (top != null && top.unknown) {
            // R15: you said you don't know what's left. Use an earlier sound basis if there is one.
            Mark basis = latest(marks, asOf, true, day);
            if (basis != null) {
                long after = flowsAfter(flows, basis, asOf, day);
                long v = basis.value + after;
                if (v >= 0) {
                    r.mark = basis;
                    r.flowsAfterMark = after;
                    r.value = v;
                    r.estimate = true;
                    return r;
                }
            } else if (interestEstimate != null) {
                r.value = interestEstimate;
                r.estimate = true;
                r.interestBased = true;
                return r;
            }
            r.unknown = true;
            r.unknownSince = top.date;
            r.mark = basis;
            r.value = 0;
            r.estimate = true;
            return r;
        }
        if (top != null) {
            long after = flowsAfter(flows, top, asOf, day);
            r.mark = top;
            long v = top.value + after;
            if (v < 0 && after < 0) {
                // More was withdrawn since the value than it was worth then: it gained in between,
                // by an unknown amount. Not a value; and not zero either (part may remain).
                r.unknown = true;
                r.value = 0;
                r.estimate = true;
            } else {
                r.flowsAfterMark = after;
                r.value = v;
                r.estimate = after != 0;
            }
        } else if (interestEstimate != null) {
            r.value = interestEstimate;
            r.estimate = true;
            r.interestBased = true;
        } else {
            r.value = Math.max(0, r.invested - r.redeemed);
        }
        return r;
    }

    /** Net money added (+) / withdrawn (−) after {@code m}, up to {@code asOf}. */
    private static long flowsAfter(List<Txn> flows, Mark m, LocalDate asOf, Day day) {
        long after = 0;
        for (Txn t : flows) {
            if (t.date.isAfter(asOf) || coveredBy(t, m, day)) continue;
            if (t.type == TxType.INVEST) after += t.amount;
            else if (t.type == TxType.REDEEM) after -= t.amount;
        }
        return after;
    }
}
