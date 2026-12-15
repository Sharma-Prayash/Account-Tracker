package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;

public class AccountsActivity extends ScrollActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fab.setVisibility(View.VISIBLE);
        fab.setOnClickListener(v -> startActivity(new Intent(this, EditAccountActivity.class)));
    }

    @Override
    protected String screenTitle() {
        return "Accounts";
    }

    @Override
    protected void render(Snapshot s) {
        Cards.Card total = Cards.add(content, "All accounts", null, null);
        Cards.big(total.body, Money.format(s.ledger.total()), 0);
        Cards.legend(total.body, Palette.LEFT, "Monthly", Money.format(s.ledger.fundTotal(Fund.MONTHLY)), 0);
        Cards.legend(total.body, Palette.SAVED, "Savings", Money.format(s.ledger.fundTotal(Fund.SAVINGS)), 0);
        Cards.legend(total.body, Palette.INDIGO, "Invest reserve", Money.format(s.ledger.fundTotal(Fund.INVEST)), 0);
        long held = s.ledger.fundTotal(Fund.HELD);
        if (held != 0) Cards.legend(total.body, Palette.TEAL, "Others' money", Money.format(held), 0);

        if (!s.planned.isEmpty()) {
            Cards.note(total.body, "Balances are as of today. After " + s.planned.size() + " planned "
                    + (s.planned.size() == 1 ? "entry" : "entries") + ": " + Money.format(s.projected.total()));
        }

        Cards.Card active = Cards.add(content, "Accounts", null, null);
        Cards.Card archived = null;
        Cards.Card closed = null;
        boolean any = false;
        for (Account a : s.accounts) {
            LinearLayout parent;
            if (a.isClosed()) {
                if (closed == null) closed = Cards.add(content, "Closed", "History kept, no new entries", null);
                parent = closed.body;
            } else if (a.archived) {
                if (archived == null) archived = Cards.add(content, "Archived", null, null);
                parent = archived.body;
            } else {
                parent = active.body;
                any = true;
            }
            row(parent, s, a);
        }
        if (!any) Cards.note(active.body, "No accounts yet. Tap + to add one.");
    }

    static void row(LinearLayout parent, Snapshot s, Account a) {
        String sub = a.type.label + " · M " + Money.compact(s.ledger.balance(a.id, Fund.MONTHLY))
                + " · S " + Money.compact(s.ledger.balance(a.id, Fund.SAVINGS))
                + " · I " + Money.compact(s.ledger.balance(a.id, Fund.INVEST))
                + (s.ledger.balance(a.id, Fund.HELD) != 0 ? " · Others " + Money.compact(s.ledger.balance(a.id, Fund.HELD)) : "");
        long total = s.ledger.accountTotal(a.id);
        Cards.Row r = Cards.row(parent, a.emoji != null ? a.emoji : a.type.emoji, Palette.orDefault(a.color, a.id),
                a.name, sub, Money.format(total), Ui.signColor(parent.getContext(), Math.min(0, total)), v -> {
                    Intent i = new Intent(parent.getContext(), AccountDetailActivity.class);
                    i.putExtra(AccountDetailActivity.EXTRA_ID, a.id);
                    parent.getContext().startActivity(i);
                });
        Ui.icon(r.icon, a.emoji != null ? a.emoji : a.type.emoji, Palette.orDefault(a.color, a.id), true);
        if (a.archived || a.isClosed()) r.root.setAlpha(0.6f);
    }
}
