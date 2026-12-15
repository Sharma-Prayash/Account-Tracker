package com.kshitij.accounttracker.domain;

import com.kshitij.accounttracker.data.entity.Txn;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Value and cost of one investment, kept strictly apart:
 * <ul>
 *   <li><b>Cost</b> is rebuilt from money flows (INVEST in, REDEEM out, plus what was invested
 *       before the app). Editing or deleting a flow changes only the cost.</li>
 *   <li><b>Value</b> comes from the latest valuation; flows after it are added on top and the
 *       result is labelled an estimate until a newer valuation is entered.</li>
 * </ul>
 * Without any valuation, the value is an interest-based estimate (RD/FD/PPF with a rate) or
 * simply invested minus withdrawn.
 *
 * <p><b>One effective order (R16–R18).</b> Everything is evaluated as a timeline:
 * <ul>
 *   <li>by date; within a day, an investment's flows by their stored position
 *       ({@link Txn#DAY_ORDER}: position, then entry order);</li>
 *   <li>a value entered WITH a withdrawal ({@link Mark#txnId}) sits right after that withdrawal:
 *       it covers exactly the activity up to and including it;</li>
 *   <li>an explicit value ("Update current value") is an END-OF-DAY value, except that one typed
 *       in before a same-day withdrawal's value was entered sits just before that withdrawal (it
 *       can't outlive a later exit). Equal entry times: end of day.</li>
 * </ul>
 *
 * <p><b>When the value is unknown (R10, R15, R19).</b> Walking the timeline from the latest
 * reliable value:
 * <ul>
 *   <li>a withdrawal that takes the estimate below zero shows the investment gained by an
 *       unknown amount: from there the value is {@link Result#unknown}. Later deposits are
 *       still recorded as cash and cost, but can't make it known again;</li>
 *   <li>"only part withdrawn, I don't know what's left" ({@link Mark#unknown}) keeps an estimate
 *       only if a sound one is running at that point, i.e. above zero: part is left, so an
 *       estimate of zero or less can't be right (R20). Otherwise it is unknown from there.</li>
 * </ul>
 * Only a later value (explicit, or entered with a withdrawal, including a full exit at 0) makes
 * it known again. Unknown is never shown as a number or silently as zero, and totals leave it out.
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
        /** The valuation the value is based on (for unknown: the last reliable one), or null. */
        public Mark mark;
        /** Net money added (+) or withdrawn (−) after the valuation, included in {@link #value}. */
        public long flowsAfterMark;
        /** True when {@link #value} isn't a value you entered for today (flows since, or interest-based). */
        public boolean estimate;
        public boolean interestBased;
        /**
         * The value can't be worked out. {@link #value} is then 0 and must not be shown or added up
         * as a value, and no gain should be shown; ask for one.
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

    /** One point on the timeline. */
    static final class Event implements Comparable<Event> {
        final LocalDate date;
        /** 0 = among the day's flows, 1 = after them (a withdrawal's value whose entry is missing), 2 = end of day. */
        final int phase;
        final long seq;
        final long txnId;
        /** −1 just before the entry, 0 the entry itself, 1 just after it. */
        final int sub;
        final long tie;
        final Txn flow;
        final Mark mark;

        Event(LocalDate date, int phase, long seq, long txnId, int sub, long tie, Txn flow, Mark mark) {
            this.date = date;
            this.phase = phase;
            this.seq = seq;
            this.txnId = txnId;
            this.sub = sub;
            this.tie = tie;
            this.flow = flow;
            this.mark = mark;
        }

        @Override
        public int compareTo(Event o) {
            int c = date.compareTo(o.date);
            if (c != 0) return c;
            if (phase != o.phase) return Integer.compare(phase, o.phase);
            if (seq != o.seq) return Long.compare(seq, o.seq);
            if (txnId != o.txnId) return Long.compare(txnId, o.txnId);
            if (sub != o.sub) return Integer.compare(sub, o.sub);
            return Long.compare(tie, o.tie);
        }
    }

    /** The timeline up to {@code asOf}, in effective order. */
    static List<Event> timeline(List<Txn> flows, List<Mark> marks, LocalDate asOf) {
        List<Event> out = new ArrayList<>();
        Map<Long, Txn> byId = new HashMap<>();
        for (Txn t : flows) {
            if (t.date.isAfter(asOf)) continue;
            if (t.type != TxType.INVEST && t.type != TxType.REDEEM) continue;
            byId.put(t.id, t);
            out.add(new Event(t.date, 0, t.daySeq, t.id, 0, 0, t, null));
        }
        if (marks == null) marks = new ArrayList<>();
        List<Mark> linked = new ArrayList<>();
        for (Mark m : marks) {
            if (m.date.isAfter(asOf) || !m.linked()) continue;
            linked.add(m);
            Txn w = byId.get(m.txnId);
            if (w != null && w.date.equals(m.date)) out.add(new Event(m.date, 0, w.daySeq, w.id, 1, m.id, null, m));
            else out.add(new Event(m.date, 1, 0, 0, 0, m.id, null, m));
        }
        for (Mark m : marks) {
            if (m.date.isAfter(asOf) || m.linked()) continue;
            // Typed in before a same-day withdrawal's value was entered: it describes the position
            // before that withdrawal, so it sits just before it (the earliest such one that day).
            Txn before = null;
            for (Mark l : linked) {
                if (!l.date.equals(m.date) || m.createdAt >= l.createdAt) continue;
                Txn w = byId.get(l.txnId);
                if (w != null && w.date.equals(m.date) && (before == null || Txn.DAY_ORDER.compare(w, before) < 0)) before = w;
            }
            if (before != null) out.add(new Event(m.date, 0, before.daySeq, before.id, -1, m.id, null, m));
            else out.add(new Event(m.date, 2, 0, 0, 0, m.id, null, m));
        }
        java.util.Collections.sort(out);
        return out;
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

        // 0 = no value yet, 1 = known (running estimate), 2 = unknown
        int state = 0;
        long running = 0;
        long after = 0;
        Mark basis = null;
        LocalDate unknownSince = null;
        boolean unknownWithoutBasis = false;
        for (Event e : timeline(flows, marks, asOf)) {
            if (e.flow != null) {
                if (state != 1) continue; // before any value: cost only; unknown: stays unknown (R19)
                long signed = e.flow.type == TxType.INVEST ? e.flow.amount : -e.flow.amount;
                running += signed;
                after += signed;
                if (signed < 0 && running < 0) {
                    // Withdrew more than the estimate: it gained by an unknown amount (R10/R19).
                    state = 2;
                    unknownSince = null;
                    unknownWithoutBasis = false;
                }
            } else if (e.mark.unknown) {
                // "I don't know what's left": keep a sound running estimate; otherwise unknown (R15).
                // R20: a PARTIAL withdrawal means something is left, so an estimate it brought to
                // zero (or below) isn't sound either. (A confirmed full exit is a value of 0, not
                // this marker, so it still gives a known zero.)
                if (state != 1 || running <= 0) {
                    if (state == 0) unknownWithoutBasis = true;
                    state = 2;
                    unknownSince = e.mark.date;
                }
            } else {
                state = 1;
                running = e.mark.value;
                after = 0;
                basis = e.mark;
                unknownSince = null;
                unknownWithoutBasis = false;
            }
        }

        if (state == 1) {
            r.mark = basis;
            r.flowsAfterMark = after;
            r.value = running;
            r.estimate = after != 0;
        } else if (state == 2) {
            if (unknownWithoutBasis && basis == null && interestEstimate != null) {
                // No value was ever entered, but the interest rate gives an estimate.
                r.value = interestEstimate;
                r.estimate = true;
                r.interestBased = true;
                return r;
            }
            r.unknown = true;
            r.unknownSince = unknownSince;
            r.mark = basis;
            r.value = 0;
            r.estimate = true;
        } else if (interestEstimate != null) {
            r.value = interestEstimate;
            r.estimate = true;
            r.interestBased = true;
        } else {
            r.value = Math.max(0, r.invested - r.redeemed);
        }
        return r;
    }
}
