package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.domain.Freq;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.TxType;

/** SIPs, RDs, subscriptions, bills, salary and standing transfers. */
public class RecurringActivity extends ScrollActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fab.setVisibility(View.VISIBLE);
        fab.setOnClickListener(v -> startActivity(new Intent(this, EditRecurringActivity.class)));
    }

    @Override
    protected String screenTitle() {
        return "Scheduled payments";
    }

    @Override
    protected void render(Snapshot s) {
        long bills = 0, inv = 0, inc = 0;
        for (RecurringRule r : s.rules) {
            if (!r.active) continue;
            long m = Recurrence.monthlyEquivalent(r.amount, r.freq);
            if (r.kind == TxType.EXPENSE) bills += m;
            else if (r.kind == TxType.INVEST) inv += m;
            else if (r.kind == TxType.INCOME) inc += m;
        }
        Cards.Card sum = Cards.add(content, "Per month", "Average of all active schedules", null);
        Cards.legend(sum.body, Palette.SPENT, "Bills & subscriptions", Money.format(bills), 0);
        Cards.legend(sum.body, Palette.INVESTED, "SIPs & RDs", Money.format(inv), 0);
        if (inc > 0) Cards.legend(sum.body, Palette.SAVED, "Scheduled income", Money.format(inc), 0);

        waiting(s);
        section(s, "Bills & subscriptions", TxType.EXPENSE);
        section(s, "Salary & income", TxType.INCOME);
        section(s, "SIPs & RDs", TxType.INVEST);
        section(s, "Transfers", TxType.TRANSFER);

        Cards.Card done = null;
        for (RecurringRule r : s.rules) {
            if (r.active) continue;
            if (done == null) done = Cards.add(content, "Finished or paused", null, null);
            row(done.body, s, r).root.setAlpha(0.6f);
        }
        if (s.rules.isEmpty()) {
            Cards.Card e = Cards.add(content, "Nothing scheduled yet", null, null);
            Cards.note(e.body, "Add each SIP, RD, rent, EMI, OTT subscription or bill once. On its date it's posted "
                    + "automatically from the right account and fund, or waits for your OK if you prefer.");
        }
    }

    private void section(Snapshot s, String title, TxType kind) {
        Cards.Card card = null;
        for (RecurringRule r : s.rules) {
            if (!r.active || r.kind != kind) continue;
            if (card == null) card = Cards.add(content, title, null, null);
            row(card.body, s, r);
        }
    }

    /** Due instalments that need a yes/no, each with one-tap buttons. */
    private void waiting(Snapshot s) {
        Cards.Card card = null;
        for (RecurringRule r : s.rules) {
            if (!s.isWaiting(r)) continue;
            if (card == null) {
                card = Cards.add(content, "Waiting for confirmation", "Tap when it actually happens", null);
            }
            Cards.Row row = row(card.body, s, r);
            row.sub("Due " + Ui.dayLabel(r.nextDue, s.today) + " · " + s.accountName(r.accountId));
            android.widget.LinearLayout bar = new android.widget.LinearLayout(this);
            bar.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            bar.setPadding(Ui.dp(this, 52), 0, 0, Ui.dp(this, 8));
            bar.addView(small(ScheduleActions.isIncome(r) ? "Credited" : "Deducted", true,
                    () -> ScheduleActions.mark(this, r, this::reload)));
            bar.addView(small("Skip", false, () -> Bg.run(this,
                    () -> com.kshitij.accounttracker.data.Repository.of(getApplicationContext()).skipDue(r.id, r.nextDue, r.revision), res -> {
                        ScheduleActions.report(this, res, "Skipped");
                        reload();
                    })));
            bar.addView(small(r.kind == TxType.EXPENSE ? "Cancelled" : "Stop", false,
                    () -> ScheduleActions.cancel(this, r, this::reload)));
            card.body.addView(bar);
        }
    }

    private com.google.android.material.button.MaterialButton small(String text, boolean primary, Runnable r) {
        com.google.android.material.button.MaterialButton b = primary
                ? new com.google.android.material.button.MaterialButton(this)
                : new com.google.android.material.button.MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setOnClickListener(v -> r.run());
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(0,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(Ui.dp(this, 6));
        b.setLayoutParams(lp);
        return b;
    }

    private Cards.Row row(android.widget.LinearLayout parent, Snapshot s, RecurringRule r) {
        StringBuilder sub = new StringBuilder(describe(r));
        if (r.active) sub.append("\nNext: ").append(Ui.dayLabel(r.nextDue, s.today));
        else if (r.endDate != null) sub.append("\nEnded ").append(Ui.shortDate(r.endDate));
        if (r.remaining != null && r.active) sub.append(" · ").append(r.remaining).append(" left");
        sub.append(r.autoPost ? " · automatic" : " · asks you first");
        sub.append(" · ").append(s.accountName(r.accountId));
        return Cards.row(parent, emoji(r, s), color(r), r.name, sub.toString(), Money.format(r.amount), 0,
                v -> ScheduleActions.menu(this, s, r, this::reload));
    }

    static String describe(RecurringRule r) {
        if (r.freq == Freq.WEEKLY) return "Every week";
        String day = Ui.ordinal(r.anchorDay);
        switch (r.freq) {
            case QUARTERLY:
                return "Every 3 months on the " + day;
            case YEARLY:
                return "Every year";
            default:
                return "Monthly on the " + day;
        }
    }

    static String emoji(RecurringRule r, Snapshot s) {
        switch (r.kind) {
            case INVEST: {
                Holding h = r.holdingId == null ? null : s.holdingById.get(r.holdingId);
                return h != null ? h.type.emoji : "📈";
            }
            case TRANSFER:
                return "⇄";
            default: {
                Category k = s.category(r.categoryId);
                return k != null ? k.emoji : (r.kind == TxType.INCOME ? "💼" : "🧾");
            }
        }
    }

    static int color(RecurringRule r) {
        switch (r.kind) {
            case INVEST:
                return Palette.PURPLE;
            case INCOME:
                return Palette.GREEN;
            case TRANSFER:
                return Palette.SLATE;
            default:
                return Palette.ORANGE;
        }
    }
}
