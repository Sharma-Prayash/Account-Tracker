package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.widget.LinearLayout;

import com.google.android.material.button.MaterialButton;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.AccountType;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.util.List;

/** One account: its total, the split into funds, quick actions, and its entries. */
public class AccountDetailActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";

    @Override
    protected String screenTitle() {
        return "Account";
    }

    @Override
    protected void render(Snapshot s) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        Account a = s.accountById.get(id);
        if (a == null) {
            finish();
            return;
        }
        setupToolbar(a.name, true);
        long total = s.ledger.accountTotal(a.id);
        String state = a.isClosed() ? "Closed on " + Ui.shortDate(a.closedOn) : a.archived ? "Archived" : "Today";
        Cards.Card head = Cards.add(content, a.type.label, state, null);
        Cards.big(head.body, Money.format(total), total < 0 ? Ui.color(this, R.color.expense) : 0);
        if (a.type == AccountType.CARD && total < 0) Cards.note(head.body, "You owe " + Money.format(-total) + " on this card.");
        int planned = s.plannedCountFor(a.id);
        if (planned > 0) {
            Cards.note(head.body, planned + " planned " + (planned == 1 ? "entry" : "entries") + " after today. Balance once "
                    + (planned == 1 ? "it happens" : "they happen") + ": " + Money.format(s.projected.accountTotal(a.id)));
        }

        long m = s.ledger.balance(a.id, Fund.MONTHLY), sv = s.ledger.balance(a.id, Fund.SAVINGS), iv = s.ledger.balance(a.id, Fund.INVEST);
        long hv = s.ledger.balance(a.id, Fund.HELD);
        Cards.stackBar(head.body, new long[]{m, sv, iv, hv}, new int[]{Palette.LEFT, Palette.SAVED, Palette.INDIGO, Palette.TEAL});
        fundRow(head.body, s, a, Fund.MONTHLY, m, Palette.LEFT);
        fundRow(head.body, s, a, Fund.SAVINGS, sv, Palette.SAVED);
        fundRow(head.body, s, a, Fund.INVEST, iv, Palette.INDIGO);
        if (hv != 0) {
            android.view.View heldRow = Cards.legend(head.body, Palette.TEAL, "Others' money", Money.format(hv), 0);
            heldRow.setOnClickListener(v -> startActivity(new Intent(this, PeopleActivity.class)));
            for (java.util.Map.Entry<com.kshitij.accounttracker.data.entity.Person, Long> e : s.heldInAccount(a.id).entrySet()) {
                com.kshitij.accounttracker.data.entity.Person p = e.getKey();
                android.view.View r = Cards.legend(head.body, 0, "      " + p.name, Money.format(e.getValue()), 0);
                r.setOnClickListener(v -> {
                    Intent i = new Intent(this, PersonDetailActivity.class);
                    i.putExtra(PersonDetailActivity.EXTRA_ID, p.id);
                    startActivity(i);
                });
            }
            head.body.addView(Ui.divider(this));
            Cards.legend(head.body, 0, "Your own money here", Money.format(s.ledger.accountOwn(a.id)), 0);
        }
        if (a.isClosed()) {
            Cards.note(head.body, "This account is closed: it takes no new entries. Reopen it from Edit account.");
            head.body.addView(action("Edit account", () -> {
                Intent i = new Intent(this, EditAccountActivity.class);
                i.putExtra(EditAccountActivity.EXTRA_ID, a.id);
                startActivity(i);
            }));
            history(s, a);
            return;
        }
        Cards.note(head.body, "Tap a fund to correct today's balance (e.g. to match your bank app). Planned entries don't count.");

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(action("Add entry", () -> {
            Intent i = new Intent(this, EditTransactionActivity.class);
            i.putExtra(EditTransactionActivity.EXTRA_ACCOUNT, a.id);
            startActivity(i);
        }), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(action("Move between funds", () -> {
            Intent i = new Intent(this, EditTransactionActivity.class);
            i.putExtra(EditTransactionActivity.EXTRA_TYPE, TxType.TRANSFER.name());
            i.putExtra(EditTransactionActivity.EXTRA_ACCOUNT, a.id);
            i.putExtra(EditTransactionActivity.EXTRA_TO_ACCOUNT, a.id);
            i.putExtra(EditTransactionActivity.EXTRA_FUND, Fund.MONTHLY.name());
            i.putExtra(EditTransactionActivity.EXTRA_TO_FUND, Fund.SAVINGS.name());
            startActivity(i);
        }), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.body.addView(actions);
        head.body.addView(action("Mark part of this balance as someone else's", () -> {
            Intent i = new Intent(this, EditTransactionActivity.class);
            i.putExtra(EditTransactionActivity.EXTRA_TYPE, TxType.HOLD_MARK.name());
            i.putExtra(EditTransactionActivity.EXTRA_ACCOUNT, a.id);
            startActivity(i);
        }));
        MaterialButton edit = action("Edit account", () -> {
            Intent i = new Intent(this, EditAccountActivity.class);
            i.putExtra(EditAccountActivity.EXTRA_ID, a.id);
            startActivity(i);
        });
        head.body.addView(edit);
        history(s, a);
    }

    private void history(Snapshot s, Account a) {
        List<Txn> list = s.txnsFor(a.id);
        Cards.Card hist = Cards.add(content, "Recent entries", list.size() + " total", null);
        if (list.isEmpty()) Cards.note(hist.body, "No entries yet.");
        for (int i = 0; i < Math.min(60, list.size()); i++) TxnDisplay.add(hist.body, list.get(i), s, true);
        if (list.size() > 60) Cards.note(hist.body, "See the Transactions tab (filter by this account) for older entries.");
    }

    private MaterialButton action(String text, Runnable r) {
        MaterialButton b = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(Ui.dp(this, 6));
        b.setLayoutParams(lp);
        return b;
    }

    private void fundRow(LinearLayout parent, Snapshot s, Account a, Fund f, long bal, int color) {
        android.view.View row = Cards.legend(parent, color, f.label, Money.format(bal), bal < 0 ? Ui.color(this, R.color.expense) : 0);
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        row.setOnClickListener(v -> askBalance(a, f, bal));
    }

    /** Correct a fund's balance. The sign is explicit, so a negative balance never flips by accident. */
    private void askBalance(Account a, Fund f, long current) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, 0, p, 0);
        Form form = new Form(this, box);
        form.help(f.help);
        Form.Toggle sign = form.toggle(null, "In credit", a.type == AccountType.CARD ? "Owed" : "Overdrawn / owed");
        boolean negative = current < 0 || (current == 0 && a.type == AccountType.CARD && f == Fund.MONTHLY);
        sign.select(negative ? 1 : 0);
        Form.Field amt = form.amount("Balance", false);
        amt.set(Money.toInput(Math.abs(current)));
        androidx.appcompat.app.AlertDialog dlg = new SecureDialogBuilder(this)
                .setTitle("Set " + f.label + " balance")
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            Long value = amt.amount();
            if (value == null) return;
            long target = sign.selected() == 1 ? -value : value;
            dlg.dismiss();
            save(() -> {
                Repository.of(getApplicationContext()).setFundBalance(a.id, f, target, "Balance correction (" + f.label + ")");
                return null;
            }, false);
        }));
        dlg.show();
    }
}
