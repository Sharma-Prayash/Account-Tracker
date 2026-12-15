package com.kshitij.accounttracker.ui;

import android.content.Intent;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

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
        Cards.big(card.body, Money.format(hs.value), 0);
        if (h.currentValue != null && h.valueUpdated != null) {
            Cards.note(card.body, "Value updated " + Ui.shortDate(h.valueUpdated));
        } else if (hs.estimated != null) {
            Cards.note(card.body, "Estimated from the interest rate (quarterly compounding).");
        } else {
            Cards.note(card.body, "Value isn't tracked yet, so it's shown as the amount invested. Tap \"Update value\".");
        }
        Cards.legend(card.body, 0, "Invested", Money.format(hs.invested), 0);
        if (h.openingInvested > 0) Cards.legend(card.body, 0, "  of which before this app", Money.format(h.openingInvested), 0);
        if (hs.redeemed > 0) Cards.legend(card.body, 0, "Withdrawn", Money.format(hs.redeemed), 0);
        long g = hs.gain();
        Cards.legend(card.body, 0, "Gain / loss", Money.signed(g) + "  (" + Ui.pct(hs.gainPct()) + ")", Ui.signColor(this, g));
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
        f.button("Update current value", false, v -> Ui.askAmount(this, "Current value",
                "What is it worth today? Check your MF app / passbook. Leave the value tracking off by choosing Cancel.",
                hs.value, amt -> save(() -> {
                    Repository.of(getApplicationContext()).updateHoldingValue(h.id, amt);
                    return null;
                }, false)));
        if (h.currentValue != null) {
            f.button("Stop tracking value", false, v -> save(() -> {
                Repository.of(getApplicationContext()).updateHoldingValue(h.id, null);
                return null;
            }, false));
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

        Cards.Card hist = Cards.add(content, "History", null, null);
        int n = 0;
        for (Txn t : s.txns) {
            if (t.holdingId == null || t.holdingId != h.id) continue;
            TxnDisplay.add(hist.body, t, s, true);
            n++;
        }
        if (n == 0) Cards.note(hist.body, "No money added through the app yet.");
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
