package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

public class HoldingDetailActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";

    @Override
    protected String screenTitle() {
        return "Investment";
    }

    @Override
    protected void render(Snapshot s) {
        Holding h = s.holdingById.get(getIntent().getLongExtra(EXTRA_ID, 0));
        if (h == null) {
            finish();
            return;
        }
        setupToolbar(h.name, true);
        Snapshot.HoldingStats hs = s.holdingStats(h);
        String sub = h.type.label + (h.institution != null && !h.institution.isEmpty() ? " · " + h.institution : "")
                + (h.closed ? " · closed" : "");
        Cards.Card card = Cards.add(content, h.type.emoji + "  Current value", sub, null);
        Cards.big(card.body, hs.unknown ? "Unknown" : Money.format(hs.value), 0);
        if (hs.unknown && hs.unknownSince != null) {
            Cards.warning(card.body, "⚠ You withdrew part of it on " + Ui.shortDate(hs.unknownSince) + " and didn't know "
                    + "what was left, so its value is unknown. It's left out of your totals, with no gain shown, until you "
                    + "enter what it's worth (\"Update current value\").");
        } else if (hs.unknown) {
            Cards.warning(card.body, "⚠ More has been withdrawn since the last value you entered ("
                    + Money.format(hs.mark.value) + " for " + Ui.shortDate(hs.mark.date) + ") than it was worth then, so it "
                    + "gained in between by an amount the app can't know. It's left out of your totals until you enter what's "
                    + "left (\"Update current value\"; enter 0 if you withdrew everything).");
        } else if (hs.mark != null) {
            String when = hs.mark.unknownDate ? "carried over from the old version (exact date unknown)"
                    : "for " + Ui.shortDate(hs.mark.date);
            Cards.note(card.body, "Value you entered " + when + ": " + Money.format(hs.mark.value) + ".");
            if (hs.flowsAfterMark != 0) {
                Cards.note(card.body, "Estimate: includes " + Money.signed(hs.flowsAfterMark)
                        + " added/withdrawn since then. Update the value to replace the estimate.");
            }
            if (hs.needsReview) {
                Cards.warning(card.body, "⚠ This carried-over value is negative, which can't be right. It's kept as recorded "
                        + "until you enter the real current value.");
            }
        } else if (hs.interestBased) {
            Cards.note(card.body, "Estimated from the interest rate (quarterly compounding).");
        } else {
            Cards.note(card.body, "Value isn't tracked yet, so it's shown as the amount invested. Tap \"Update current value\".");
        }
        Cards.legend(card.body, 0, "Invested", Money.format(hs.invested), 0);
        if (h.openingInvested > 0) Cards.legend(card.body, 0, "  of which before this app", Money.format(h.openingInvested), 0);
        if (hs.redeemed > 0) Cards.legend(card.body, 0, "Withdrawn", Money.format(hs.redeemed), 0);
        if (!hs.unknown) {
            long g = hs.gain();
            Cards.legend(card.body, 0, "Gain / loss", Money.signed(g) + "  (" + Ui.pct(hs.gainPct()) + ")", Ui.signColor(this, g));
        }
        if (h.rateBp > 0) Cards.legend(card.body, 0, "Interest rate", String.format(Locale.ENGLISH, "%.2f%% p.a.", h.rateBp / 100.0), 0);
        if (h.startDate != null) Cards.legend(card.body, 0, "Started", Ui.shortDate(h.startDate), 0);
        if (h.maturityDate != null) Cards.legend(card.body, 0, "Matures", Ui.shortDate(h.maturityDate), 0);
        if (hs.maturityEstimate != null) Cards.legend(card.body, 0, "Estimated maturity value", Money.format(hs.maturityEstimate), 0);
        if (h.accountId != null) Cards.legend(card.body, 0, "Paid from", s.accountName(h.accountId), 0);

        Form f = new Form(this, card.body);
        if (!h.closed) {
            f.button("Add money", true, v -> open(h, TxType.INVEST));
            f.button("Withdraw / redeem", false, v -> open(h, TxType.REDEEM));
        }
        f.button("Update current value", false, v -> askValue(s, h, hs.value));
        List<Valuation> marks = s.valuationsOf(h.id);
        if (!marks.isEmpty()) {
            f.button("Stop tracking value", false, v -> Ui.confirm(this, "Stop tracking the value?",
                    "All " + marks.size() + " value(s) entered for this investment are removed. It's then shown at the amount "
                            + "invested (or an interest estimate). Money added or withdrawn is not affected.", "Remove values",
                    () -> save(() -> {
                        Repository.of(getApplicationContext()).clearValuations(h.id);
                        return null;
                    }, false)));
        }
        f.button("Edit details", false, v -> {
            Intent i = new Intent(this, EditHoldingActivity.class);
            i.putExtra(EditHoldingActivity.EXTRA_ID, h.id);
            startActivity(i);
        });

        Cards.Card sched = Cards.add(content, "Monthly instalment", "SIP / RD auto-debit", null);
        RecurringRule r = s.activeRuleFor(h.id);
        if (r != null) {
            String line = Money.format(r.amount) + " " + r.freq.label.toLowerCase(Locale.ENGLISH)
                    + " from " + s.accountName(r.accountId) + " (" + r.fund.label + ")";
            String next = "Next: " + Ui.dayLabel(r.nextDue, s.today) + (r.remaining != null ? " · " + r.remaining + " left" : "")
                    + (r.autoPost ? " · automatic" : " · needs confirmation");
            Cards.row(sched.body, "🔁", Palette.PURPLE, line, next, null, 0, v -> {
                Intent i = new Intent(this, EditRecurringActivity.class);
                i.putExtra(EditRecurringActivity.EXTRA_ID, r.id);
                startActivity(i);
            });
        } else if (!h.closed) {
            Cards.note(sched.body, "No schedule yet. Set one up so each instalment is deducted from the right account automatically.");
            new Form(this, sched.body).button("Set up SIP / RD instalment", false, v -> {
                Intent i = new Intent(this, EditRecurringActivity.class);
                i.putExtra(EditRecurringActivity.EXTRA_HOLDING, h.id);
                startActivity(i);
            });
        }

        if (!marks.isEmpty()) {
            Cards.Card vc = Cards.add(content, "Value history", "Separate from money added or withdrawn", null);
            for (int i = marks.size() - 1; i >= 0; i--) {
                Valuation m = marks.get(i);
                String detail = (m.unknownDate ? "Date unknown (carried over " + Ui.shortDate(m.date) + ")" : Ui.date(m.date))
                        + (m.note != null && !m.note.isEmpty() ? "\n" + m.note : "")
                        + (m.needsReview() ? "\n⚠ Needs review" : "");
                String shown = m.isUnknownMarker() ? "Unknown" : Money.format(m.value);
                Cards.row(vc.body, "📌", Palette.PURPLE, m.txnId != null ? "After a withdrawal" : "Value", detail, shown, 0, v -> Ui.confirm(this,
                        "Delete this value?", shown + " entered for " + Ui.date(m.date)
                                + ". Money flows are not affected.", "Delete", () -> save(() -> {
                            Repository.of(getApplicationContext()).deleteValuation(m.id);
                            return null;
                        }, false)));
            }
        }

        Cards.Card hist = Cards.add(content, "History", null, null);
        int n = 0;
        for (Txn t : s.txns) {
            if (t.holdingId == null || t.holdingId != h.id) continue;
            TxnDisplay.add(hist.body, t, s, true);
            n++;
        }
        if (n == 0) Cards.note(hist.body, "No money added through the app yet.");
    }

    /**
     * Records what the whole investment is worth on a day. It never changes money flows, and
     * correcting a flow later never changes this value.
     */
    private void askValue(Snapshot s, Holding h, long current) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, 0, p, 0);
        Form form = new Form(this, box);
        form.help("What is it worth? Check your MF app / passbook.");
        Form.Field amt = form.amount("Value", false);
        amt.set(Money.toInput(Math.max(0, current)));
        final LocalDate[] day = {s.today};
        Form.Field dateF = form.picker("Value on", v -> { });
        dateF.set(Ui.date(day[0]));
        dateF.edit.setOnClickListener(v -> Ui.pickDate(this, day[0], d -> {
            day[0] = d;
            dateF.set(Ui.date(d));
        }));
        form.help("Money added or withdrawn on or before this day is treated as included in the value.");
        AlertDialog dlg = new SecureDialogBuilder(this)
                .setTitle("Current value")
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            Long value = amt.amount();
            if (value == null) return;
            if (day[0].isAfter(s.today)) {
                dateF.error("A value can't be dated in the future");
                return;
            }
            dlg.dismiss();
            save(() -> {
                Repository.of(getApplicationContext()).addValuation(h.id, day[0], value, null);
                return null;
            }, false);
        }));
        dlg.show();
    }

    private void open(Holding h, TxType type) {
        Intent i = new Intent(this, EditTransactionActivity.class);
        i.putExtra(EditTransactionActivity.EXTRA_TYPE, type.name());
        i.putExtra(EditTransactionActivity.EXTRA_HOLDING, h.id);
        if (h.accountId != null) i.putExtra(EditTransactionActivity.EXTRA_ACCOUNT, h.accountId);
        if (type == TxType.REDEEM) i.putExtra(EditTransactionActivity.EXTRA_FUND, "SAVINGS");
        startActivity(i);
    }
}
