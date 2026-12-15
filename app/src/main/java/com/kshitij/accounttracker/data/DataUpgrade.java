package com.kshitij.accounttracker.data;

import android.content.Context;

import com.kshitij.accounttracker.data.entity.AuditEvent;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.FinanceConfig;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.CycleCalculator;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One-time, in-place upgrade of existing data after the v2 → v3 schema migration (which only adds
 * empty columns and tables). Runs once, in ONE transaction, the first time the database is used:
 * if it is interrupted, nothing is half-done and it simply runs again next time.
 *
 * <ol>
 *   <li>Financial settings are copied from preferences into {@link FinanceConfig} (marker:
 *       {@link FinanceConfig#dataVersion}).</li>
 *   <li>Old automatic end-of-cycle moves are linked to their cycle when that is unambiguous;
 *       other automatic transfers are flagged for review, never changed.</li>
 *   <li>Entries dated after today are flagged for review (they now count only from their date).</li>
 *   <li>Schedule entries get their occurrence date where it is certain.</li>
 *   <li>Each manually tracked investment value becomes a dated valuation (or one with an explicit
 *       unknown date); a negative value is kept as is and flagged, never replaced by zero.</li>
 * </ol>
 * No amount is changed and no row is deleted.
 */
public final class DataUpgrade {
    /**
     * 3 = the v0.3 row upgrade; 4 = R17 (legacy before/after answers turned into per-day positions).
     * A database at 3 runs only the newer step, never the row upgrade again.
     */
    public static final int CURRENT = 4;
    static final int ROWS_UPGRADED = 3;
    static final String ROLLOVER_NOTE_PREFIX = "Unspent from cycle";

    private DataUpgrade() {}

    /** The config row, creating/upgrading it (and the data) first if needed. */
    public static FinanceConfig ensure(Context c, AppDatabase db) {
        AppDao dao = db.dao();
        FinanceConfig cfg = dao.config();
        if (cfg != null && cfg.dataVersion >= CURRENT) return cfg;
        return db.runInTransaction(() -> {
            FinanceConfig cur = dao.config();
            if (cur != null && cur.dataVersion >= CURRENT) return cur;
            Settings legacy = Settings.of(c);
            if (cur == null) {
                cur = new FinanceConfig();
                cur.cycleStartDay = legacy.legacyCycleStartDay();
                cur.salaryDriven = legacy.legacyEarlySalary();
                cur.rollover = legacy.legacyRollover();
                cur.currency = legacy.currency();
                cur.lastClosedEnd = legacy.legacyLastClosedEnd();
                cur.dataVersion = 0;
            }
            LocalDate today = AppClock.today();
            List<Txn> txns = dao.txns();
            Map<Long, Txn> before = new HashMap<>();
            for (Txn t : txns) before.put(t.id, t.copy());
            List<Valuation> newMarks = new ArrayList<>();
            Set<Long> valued = new HashSet<>();
            List<Valuation> existing = dao.valuations();
            for (Valuation v : existing) valued.add(v.holdingId);
            Report report = cur.dataVersion < ROWS_UPGRADED
                    ? upgradeRows(txns, dao.rules(), dao.holdings(), valued, dao.categories(), cur, today, newMarks)
                    : new Report();
            report.orderReview = convertLegacyOrder(txns, existing);
            for (Txn t : txns) {
                Txn old = before.get(t.id);
                if (old != null && changed(old, t)) dao.update(t);
            }
            for (Valuation v : newMarks) dao.insert(v);
            cur.dataVersion = CURRENT;
            cur.revision++;
            cur.updatedAt = AppClock.nowMillis();
            dao.putConfig(cur);
            AuditEvent e = new AuditEvent();
            e.at = AppClock.nowMillis();
            e.action = "upgrade";
            e.outcome = "ok";
            e.detail = report.summary();
            dao.insert(e);
            return cur;
        });
    }

    private static boolean changed(Txn a, Txn b) {
        return a.flags != b.flags || a.daySeq != b.daySeq || !same(a.cycleEnd, b.cycleEnd)
                || !same(a.occurrenceDate, b.occurrenceDate);
    }

    /**
     * R17/R18: schema-4 test builds stored "before / after the withdrawal with a value that day" as
     * flags relative to an unnamed withdrawal. Each affected investment-day is turned once into
     * explicit positions ({@link Txn#daySeq}) using the reading those builds used (relative to the
     * latest withdrawal with a value that day; no answer = the order entered), the flags are
     * cleared, and its entries are marked for review: an answer that was overwritten can't always
     * be reconstructed. Pure; also used when restoring a backup. Idempotent (no flags remain).
     *
     * @return how many investment-days were converted
     */
    public static int convertLegacyOrder(List<Txn> txns, List<Valuation> valuations) {
        Set<Long> linked = new HashSet<>();
        for (Valuation v : valuations) if (v.txnId != null) linked.add(v.txnId);
        Map<String, List<Txn>> days = new HashMap<>();
        Set<String> flagged = new java.util.TreeSet<>();
        for (Txn t : txns) {
            boolean flow = t.holdingId != null && (t.type == TxType.INVEST || t.type == TxType.REDEEM);
            if (!flow) {
                t.flags &= ~Txn.ORDER_FLAGS; // meaningless here
                continue;
            }
            String k = t.holdingId + ":" + t.date;
            List<Txn> d = days.get(k);
            if (d == null) {
                d = new ArrayList<>();
                days.put(k, d);
            }
            d.add(t);
            if ((t.flags & Txn.ORDER_FLAGS) != 0) flagged.add(k);
        }
        for (String k : flagged) {
            List<Txn> d = days.get(k);
            d.sort((a, b) -> Long.compare(a.id, b.id));
            Txn anchor = null;
            for (Txn t : d) {
                if (t.type == TxType.REDEEM && linked.contains(t.id) && (anchor == null || t.id > anchor.id)) anchor = t;
            }
            List<Txn> ordered = new ArrayList<>();
            if (anchor == null) {
                ordered.addAll(d);
            } else {
                List<Txn> after = new ArrayList<>();
                for (Txn t : d) {
                    if (t == anchor) continue;
                    boolean earlier = t.has(Txn.FLAG_BEFORE_SAME_DAY_VALUE)
                            || (!t.has(Txn.FLAG_AFTER_SAME_DAY_VALUE) && t.id < anchor.id);
                    if (earlier) ordered.add(t);
                    else after.add(t);
                }
                ordered.add(anchor);
                ordered.addAll(after);
            }
            long seq = 1;
            for (Txn t : ordered) {
                t.daySeq = seq++;
                t.flags = (t.flags & ~Txn.ORDER_FLAGS) | Txn.FLAG_REVIEW_LEGACY;
            }
        }
        return flagged.size();
    }

    private static boolean same(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    /** What an upgrade did (for the audit log and the restore review). */
    public static final class Report {
        public int rolloversLinked;
        public int flaggedLegacy;
        public int flaggedFuture;
        public int occurrencesLinked;
        public int valuationsCarried;
        /** Investment-days whose old before/after answers were turned into positions (R17). */
        public int orderReview;
        public final List<String> review = new ArrayList<>();

        String summary() {
            return "rollovers linked " + rolloversLinked + ", legacy flagged " + flaggedLegacy + ", future flagged "
                    + flaggedFuture + ", schedule links " + occurrencesLinked + ", values carried " + valuationsCarried
                    + ", same-day orders to review " + orderReview;
        }
    }

    /**
     * Upgrades rows from an older version in memory (used for the database AND for restoring an
     * older backup). Modifies {@code txns} and {@code cfg} in place, appends new valuations to
     * {@code outMarks}. Never changes an amount or removes a row.
     *
     * @param alreadyValued holdings that already have valuations (left alone)
     */
    public static Report upgradeRows(List<Txn> txns, List<RecurringRule> rules, List<Holding> holdings,
                                     Set<Long> alreadyValued, List<Category> categories, FinanceConfig cfg,
                                     LocalDate today, List<Valuation> outMarks) {
        Report rep = new Report();

        // 1. Old rollover rows → linked to their cycle; other automatic transfers → review.
        for (Txn t : txns) {
            if (!t.system || t.type != TxType.TRANSFER || t.cycleEnd != null) continue;
            boolean pattern = t.toAccountId != null && t.toAccountId == t.accountId
                    && t.fund == Fund.MONTHLY && t.toFund == Fund.SAVINGS
                    && t.note != null && t.note.startsWith(ROLLOVER_NOTE_PREFIX);
            if (pattern) {
                t.cycleEnd = t.date;
                rep.rolloversLinked++;
            } else if ((t.flags & Txn.FLAG_REVIEW_LEGACY) == 0) {
                t.flags |= Txn.FLAG_REVIEW_LEGACY;
                rep.flaggedLegacy++;
            }
        }
        // Two linked moves for the same cycle and account can't be told apart: keep the first linked,
        // unlink and flag the others (they stay as ordinary transfers).
        Set<String> seenMove = new HashSet<>();
        for (Txn t : txns) {
            if (t.cycleEnd == null) continue;
            if (!seenMove.add(t.cycleEnd + ":" + t.accountId)) {
                t.cycleEnd = null;
                t.flags |= Txn.FLAG_REVIEW_LEGACY;
                rep.rolloversLinked--;
                rep.flaggedLegacy++;
            }
        }

        // 2. Entries dated in the future → review.
        for (Txn t : txns) {
            if (t.date.isAfter(today) && (t.flags & Txn.FLAG_REVIEW_FUTURE) == 0) {
                t.flags |= Txn.FLAG_REVIEW_FUTURE;
                rep.flaggedFuture++;
            }
        }

        // 3. Schedule entries → occurrence date, only where certain: the only entry of that schedule
        //    on that date, and before the schedule's next due date (so it can't claim a future one).
        Map<Long, LocalDate> nextDue = new HashMap<>();
        for (RecurringRule r : rules) nextDue.put(r.id, r.nextDue);
        Map<String, Integer> perDay = new HashMap<>();
        Set<String> taken = new HashSet<>();
        for (Txn t : txns) {
            if (t.recurringId == null) continue;
            if (t.occurrenceDate != null) {
                taken.add(t.recurringId + ":" + t.occurrenceDate);
                continue;
            }
            String k = t.recurringId + ":" + t.date;
            Integer n = perDay.get(k);
            perDay.put(k, n == null ? 1 : n + 1);
        }
        for (Txn t : txns) {
            if (t.recurringId == null || t.occurrenceDate != null) continue;
            LocalDate due = nextDue.get(t.recurringId);
            String k = t.recurringId + ":" + t.date;
            Integer n = perDay.get(k);
            if (due != null && t.date.isBefore(due) && n != null && n == 1 && !taken.contains(k)) {
                t.occurrenceDate = t.date;
                taken.add(k);
                rep.occurrencesLinked++;
            }
        }

        // 4. Manually tracked values → valuations.
        for (Holding h : holdings) {
            if (h.currentValue == null || alreadyValued.contains(h.id)) continue;
            Valuation v = legacyValuation(h, txns, today);
            outMarks.add(v);
            rep.valuationsCarried++;
            if (v.needsReview()) {
                rep.review.add("Investment \"" + h.name + "\" had a negative value (" + com.kshitij.accounttracker.domain.Money.formatRaw(v.value)
                        + "). It was kept as recorded and marked for review: enter its real current value.");
            }
        }

        // 5. Where the rollover started tracking.
        if (cfg.rolloverFrom == null && cfg.lastClosedEnd != null) {
            LocalDate earliest = null;
            for (Txn t : txns) {
                if (t.cycleEnd != null && (earliest == null || t.cycleEnd.isBefore(earliest))) earliest = t.cycleEnd;
            }
            if (earliest != null) {
                CycleCalculator calc = new CycleCalculator(cfg.cycleStartDay, cfg.salaryDriven,
                        Snapshot.salaryDates(txns, Snapshot.salaryCategoryIds(categories), today));
                LocalDate start = calc.cycleFor(earliest).start.minusDays(1);
                cfg.rolloverFrom = start.isBefore(cfg.lastClosedEnd) ? start : cfg.lastClosedEnd;
            } else {
                // Nothing was ever swept: closed cycles keep whatever they carried forward.
                cfg.rolloverFrom = cfg.lastClosedEnd;
            }
        }
        return rep;
    }

    /**
     * The v0.2 "current value" was the last value typed in, moved up/down by every later
     * investment/withdrawal. If nothing was added or withdrawn after the day it was typed in, it is
     * still exactly that day's value. Otherwise it is the running value as of today, with its real
     * date unknown: it is stored as of today and marked so.
     */
    static Valuation legacyValuation(Holding h, List<Txn> txns, LocalDate today) {
        boolean flowsAfter = false;
        for (Txn t : txns) {
            if (t.holdingId == null || t.holdingId != h.id) continue;
            if (t.type != TxType.INVEST && t.type != TxType.REDEEM) continue;
            if (h.valueUpdated == null || t.date.isAfter(h.valueUpdated)) {
                flowsAfter = true;
                break;
            }
        }
        Valuation v = new Valuation();
        v.holdingId = h.id;
        v.value = h.currentValue;
        v.createdAt = AppClock.nowMillis();
        if (!flowsAfter && h.valueUpdated != null && !h.valueUpdated.isAfter(today)) {
            v.date = h.valueUpdated;
            v.unknownDate = false;
            v.note = "Value entered in v0.2";
        } else {
            v.date = today;
            v.unknownDate = true;
            v.note = "Carried over from v0.2" + (h.valueUpdated != null ? " (last typed in " + h.valueUpdated
                    + ", plus money added or withdrawn since)" : "");
        }
        if (v.value < 0) v.flags |= Valuation.FLAG_NEEDS_REVIEW;
        return v;
    }
}
