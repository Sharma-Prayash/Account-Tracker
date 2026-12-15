package com.kshitij.accounttracker.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/**
 * Confirming scheduled payments by hand (subscriptions, bills, salary whose date or amount varies):
 * the due-date question, "mark deducted / credited" with the real date and amount, skip, and
 * cancelling a subscription.
 */
public final class ScheduleActions {
    private ScheduleActions() {}

    static boolean isIncome(RecurringRule r) {
        return r.kind == TxType.INCOME;
    }

    static String markLabel(RecurringRule r) {
        switch (r.kind) {
            case INCOME:
                return "Mark as credited";
            case INVEST:
                return "Mark instalment as paid";
            case TRANSFER:
                return "Mark as done";
            default:
                return "Mark as deducted";
        }
    }

    static String question(RecurringRule r) {
        String when = Ui.dayLabel(r.nextDue, AppClock.today());
        switch (r.kind) {
            case INCOME:
                return r.name + " (" + Money.format(r.amount) + ") was expected " + when + ". Has it been credited?";
            case INVEST:
                return r.name + " (" + Money.format(r.amount) + ") was due " + when + ". Has the instalment been debited?";
            default:
                return r.name + " (" + Money.format(r.amount) + ") was due " + when + ". Have the charges been deducted?";
        }
    }

    /**
     * Asks about every due occurrence of every ask-first schedule, each exactly once per session:
     * after each answer the list is read again, so a schedule that missed three dates is asked
     * about three times (oldest first). "Not yet" stops asking for that schedule until it's
     * marked or skipped under Scheduled payments. Then runs {@code done}.
     */
    public static void promptAll(Activity a, Runnable done) {
        loop(a, new HashSet<>(), done);
    }

    /**
     * One question per schedule version and instalment: if the schedule is edited while its
     * question is open (R12), the answer is refused and it is asked again with the new details.
     */
    private static String key(RecurringRule r) {
        return r.id + ":" + r.nextDue + ":" + r.revision;
    }

    private static void loop(Activity a, Set<String> asked, Runnable done) {
        if (!Bg.alive(a)) {
            done.run();
            return;
        }
        Context app = a.getApplicationContext();
        Bg.run(a, () -> Snapshot.loadLookups(app), s -> {
            RecurringRule next = null;
            for (RecurringRule r : s.rulesNeedingAnswer()) {
                if (!asked.contains(key(r))) {
                    next = r;
                    break;
                }
            }
            if (next == null) {
                done.run();
                return;
            }
            asked.add(key(next));
            int due = Recurrence.dueUpTo(next, s.today, 1200).size();
            prompt(a, next, due, () -> loop(a, asked, done));
        }, e -> done.run());
    }

    private static void prompt(Activity a, RecurringRule r, int dueCount, Runnable next) {
        boolean income = isIncome(r);
        LocalDate due = r.nextDue; // the instalment this dialog is about
        long rev = r.revision;     // …and the version of the schedule it shows
        String count = dueCount > 1 ? "\n\n(" + dueCount + " instalments of this schedule are due; this is the oldest.)" : "";
        new SecureDialogBuilder(a)
                .setTitle(income ? "Payment check: income" : "Payment check")
                .setMessage(question(r) + count + "\n\n\"Not yet\" keeps it waiting under Scheduled payments, where you can "
                        + "mark it when it actually happens.")
                .setPositiveButton(income ? "Yes, credited" : "Yes, done", (d, w) -> mark(a, r, next))
                .setNegativeButton("Not yet", (d, w) -> Bg.run(a,
                        () -> Repository.of(a.getApplicationContext()).answerNotYet(r.id, due, rev),
                        res -> {
                            report(a, res, null);
                            next.run();
                        }, e -> failed(a, e, next)))
                .setNeutralButton(r.kind == TxType.EXPENSE ? "Cancelled" : "Skip this one", (d, w) -> {
                    if (r.kind == TxType.EXPENSE) cancel(a, r, next);
                    else Bg.run(a, () -> Repository.of(a.getApplicationContext()).skipDue(r.id, due, rev), res -> {
                        report(a, res, "Skipped");
                        next.run();
                    }, e -> failed(a, e, next));
                })
                .setCancelable(false)
                .show();
    }

    /** Record it with the real amount and date (defaults: scheduled amount, today). */
    public static void mark(Activity a, RecurringRule r, Runnable done) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 20);
        box.setPadding(p, 0, p, 0);
        Form f = new Form(a, box);
        Form.Field amount = f.amount("Amount", false);
        amount.set(Money.toInput(r.amount));
        final LocalDate due = r.nextDue; // the instalment this dialog settles, checked again when saving
        final long rev = r.revision;     // the details shown (amount, account): checked again too
        final LocalDate[] date = {AppClock.today()};
        Form.Field dateF = f.picker(isIncome(r) ? "Credited on" : "Deducted on", v -> {});
        dateF.set(Ui.date(date[0]));
        dateF.edit.setOnClickListener(v -> Ui.pickDate(a, date[0], d -> {
            date[0] = d;
            dateF.set(Ui.date(d));
        }));
        f.help("This settles the instalment due " + Ui.date(r.nextDue) + ". The entry is saved with the date above (and the time you mark it); the schedule then moves to its next date.");
        AlertDialog dlg = new SecureDialogBuilder(a)
                .setTitle(markLabel(r) + ": " + r.name)
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", (d, w) -> done.run())
                .setCancelable(false)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Long amt = amount.amount();
            if (amt == null) return;
            if (amt == 0) {
                amount.error("Must be more than zero");
                return;
            }
            dlg.dismiss();
            Bg.run(a, () -> Repository.of(a.getApplicationContext()).markRule(r.id, due, rev, amt, date[0]), res -> {
                report(a, res, "Recorded " + Money.format(amt));
                done.run();
            }, e -> failed(a, e, done));
        }));
        dlg.show();
    }

    /** Says what actually happened: success only for a write that was committed. */
    static void report(Activity a, Repository.MarkResult res, String okText) {
        switch (res) {
            case RECORDED:
                if (okText != null) Ui.toast(a, okText);
                break;
            case ALREADY_RECORDED:
                Ui.toast(a, "That instalment was already recorded. Nothing new was saved.");
                break;
            case STALE:
                Ui.toast(a, "This schedule has already moved on to its next date. Nothing was saved.");
                break;
            case CHANGED:
                Ui.toast(a, "This schedule was edited after this screen opened, so nothing was saved. Check the updated details.");
                break;
            default:
                Ui.toast(a, "This schedule no longer exists or has ended. Nothing was saved.");
        }
    }

    /** A write failed: say so, and still continue the flow so nothing gets stuck. */
    private static void failed(Activity a, Exception e, Runnable then) {
        Ui.toast(a, "Couldn't save: " + e.getMessage());
        then.run();
    }

    /**
     * Ends a subscription/schedule today. {@code done} runs exactly once, whether the user ends
     * it, taps "Keep it", or dismisses the dialog with Back.
     */
    public static void cancel(Activity a, RecurringRule r, Runnable done) {
        final boolean[] handled = {false};
        final long rev = r.revision; // the version shown: an edited schedule isn't ended by this dialog
        AlertDialog dlg = new SecureDialogBuilder(a)
                .setTitle(r.kind == TxType.EXPENSE ? "Subscription cancelled?" : "Stop this schedule?")
                .setMessage(r.name + " ends today (" + Ui.date(AppClock.today()) + "). Nothing more will be recorded or asked. "
                        + "Past entries stay in your history.")
                .setPositiveButton("End it", (d, w) -> {
                    handled[0] = true;
                    Bg.run(a, () -> Repository.of(a.getApplicationContext()).cancelRule(r.id, AppClock.today(), rev), res -> {
                        report(a, res, null);
                        done.run();
                    }, e -> failed(a, e, done));
                })
                .setNegativeButton("Keep it", null)
                .create();
        dlg.setOnDismissListener(d -> {
            if (!handled[0]) {
                handled[0] = true;
                done.run();
            }
        });
        dlg.show();
    }

    /** Everything you can do with one schedule. */
    public static void menu(Activity a, Snapshot s, RecurringRule r, Runnable done) {
        if (!r.active) {
            Intent i = new Intent(a, EditRecurringActivity.class);
            i.putExtra(EditRecurringActivity.EXTRA_ID, r.id);
            a.startActivity(i);
            return;
        }
        boolean waiting = !r.nextDue.isAfter(s.today);
        String[] items = {
                markLabel(r) + (waiting ? "" : " (early)"),
                "Skip " + Ui.dayLabel(r.nextDue, s.today) + "'s instalment",
                r.kind == TxType.EXPENSE ? "Subscription cancelled: end it today" : "Stop this schedule today",
                "Edit schedule"};
        Ui.pick(a, r.name + " · " + Money.format(r.amount), items, w -> {
            switch (w) {
                case 0:
                    mark(a, r, done);
                    break;
                case 1:
                    Bg.run(a, () -> Repository.of(a.getApplicationContext()).skipDue(r.id, r.nextDue, r.revision), res -> {
                        report(a, res, "Skipped");
                        done.run();
                    }, e -> failed(a, e, done));
                    break;
                case 2:
                    cancel(a, r, done);
                    break;
                default:
                    Intent i = new Intent(a, EditRecurringActivity.class);
                    i.putExtra(EditRecurringActivity.EXTRA_ID, r.id);
                    a.startActivity(i);
            }
        });
    }
}
