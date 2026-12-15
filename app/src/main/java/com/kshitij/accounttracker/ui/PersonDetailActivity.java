package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.widget.LinearLayout;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.LoanCalculator;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.util.List;
import java.util.Locale;

/** One person: what they owe you, what of theirs you hold, actions, and history. */
public class PersonDetailActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";

    @Override
    protected String screenTitle() {
        return "Person";
    }

    @Override
    protected void render(Snapshot s) {
        Person p = s.personById.get(getIntent().getLongExtra(EXTRA_ID, 0));
        if (p == null) {
            finish();
            return;
        }
        setupToolbar(p.name, true);

        long owes = s.owedBy(p.id);
        long held = s.heldFor(p.id, null);
        Cards.Card head = Cards.add(content, (p.emoji != null ? p.emoji + "  " : "") + p.name, p.note, null);
        Cards.legend(head.body, Palette.ORANGE, "Owes you", Money.format(owes), owes > 0 ? Ui.color(this, R.color.income) : 0);
        Cards.legend(head.body, Palette.TEAL, "Their money you hold", Money.format(held), 0);
        Long holdingAccount = null;
        long most = 0;
        for (Account a : s.accounts) {
            long h = s.heldFor(p.id, a.id);
            if (h != 0) Cards.legend(head.body, 0, "    in " + a.name, Money.format(h), 0);
            if (h > most) {
                most = h;
                holdingAccount = a.id;
            }
        }
        final Long payoutAccount = holdingAccount;

        Form f = new Form(this, head.body);
        f.button("Lend money", true, v -> {
            Intent i = new Intent(this, EditLoanActivity.class);
            i.putExtra(EditLoanActivity.EXTRA_PERSON, p.id);
            startActivity(i);
        });
        f.button("I received their money", false, v -> open(TxType.HOLD_IN, p.id, null));
        f.button("Mark money already in my account as theirs", false, v -> open(TxType.HOLD_MARK, p.id, null));
        if (held > 0) {
            // Pay-outs start on the account that actually holds their money (the largest share).
            f.button("Give back / pay for them", false, v -> open(TxType.HOLD_OUT, p.id, payoutAccount));
            f.button("Their money becomes mine", false, v -> open(TxType.HOLD_RELEASE, p.id, payoutAccount));
        }
        f.button("Edit person", false, v -> PeopleActivity.editPerson(this, p, null));

        List<Loan> loans = s.loansOf(p.id);
        Cards.Card lc = Cards.add(content, "Loans", loans.isEmpty() ? "Nothing lent yet" : null, null);
        for (Loan l : loans) loanRow(lc.body, s, l);

        List<Txn> hist = s.txnsForPerson(p.id);
        Cards.Card hc = Cards.add(content, "History", null, null);
        if (hist.isEmpty()) Cards.note(hc.body, "No entries yet.");
        for (Txn t : hist) TxnDisplay.add(hc.body, t, s, true);

        if (owes == 0 && held == 0) {
            new Form(this, hc.body).dangerButton("Delete person", v -> Bg.run(this,
                    () -> Repository.of(getApplicationContext()).deleteOrArchivePerson(p), deleted -> {
                        Ui.toast(this, deleted ? "Deleted" : "They have history, so they were archived instead.");
                        finish();
                    }));
        }
    }

    private void open(TxType type, long personId, Long accountId) {
        Intent i = new Intent(this, EditTransactionActivity.class);
        i.putExtra(EditTransactionActivity.EXTRA_TYPE, type.name());
        i.putExtra(EditTransactionActivity.EXTRA_PERSON, personId);
        if (accountId != null) i.putExtra(EditTransactionActivity.EXTRA_ACCOUNT, (long) accountId);
        startActivity(i);
    }

    static String interestText(Loan l) {
        if (Loan.INTEREST_SIMPLE.equals(l.interestType) && l.rateBp > 0) {
            return l.ratePerMonth
                    ? String.format(Locale.ENGLISH, "%.2f%% per month", l.rateBp / 1200.0)
                    : String.format(Locale.ENGLISH, "%.2f%% per year", l.rateBp / 100.0);
        }
        if (Loan.INTEREST_FIXED.equals(l.interestType)) return "+" + Money.format(l.fixedInterest) + " fixed";
        return "No interest";
    }

    private void loanRow(LinearLayout parent, Snapshot s, Loan l) {
        LoanCalculator.Status st = s.loanStatus(l);
        StringBuilder sub = new StringBuilder();
        sub.append("Given ").append(Money.format(st.given));
        if (l.startDate != null) sub.append(" from ").append(Ui.shortDate(l.startDate));
        sub.append(" · ").append(interestText(l));
        if (st.repaid > 0) sub.append("\nRepaid ").append(Money.format(st.repaid));
        if (st.interestDue > 0) sub.append(" · interest due ").append(Money.format(st.interestDue));
        if (l.dueDate != null && !l.closed) {
            boolean overdue = s.today.isAfter(l.dueDate) && !st.settled();
            sub.append("\n").append(overdue ? "⚠ Overdue since " : "Due ").append(Ui.shortDate(l.dueDate));
        }
        if (st.overpaid() > 0) sub.append("\nOverpaid by ").append(Money.format(st.overpaid()));
        if (l.closed) sub.append("\nClosed");
        String title = l.title.isEmpty() ? "Loan" : l.title;
        Cards.Row r = Cards.row(parent, "🤝", Palette.ORANGE, title, sub.toString(),
                st.settled() ? "Settled" : Money.format(st.totalDue()),
                st.settled() ? Ui.color(this, R.color.text_secondary) : Ui.color(this, R.color.income), v -> loanActions(s, l, st));
        if (l.closed) r.root.setAlpha(0.6f);
    }

    private void loanActions(Snapshot s, Loan l, LoanCalculator.Status st) {
        CharSequence[] items = l.closed
                ? new CharSequence[]{"Edit / reopen loan"}
                : new CharSequence[]{"Record a repayment", "Lend more on this loan", "Edit loan", st.settled() ? "Close (settled)" : "Close / write off"};
        Ui.pick(this, l.title.isEmpty() ? "Loan" : l.title, items, w -> {
            if (l.closed || w == 2) {
                Intent i = new Intent(this, EditLoanActivity.class);
                i.putExtra(EditLoanActivity.EXTRA_ID, l.id);
                startActivity(i);
            } else if (w == 0 || w == 1) {
                Intent i = new Intent(this, EditTransactionActivity.class);
                i.putExtra(EditTransactionActivity.EXTRA_TYPE, (w == 0 ? TxType.LEND_RETURN : TxType.LEND).name());
                i.putExtra(EditTransactionActivity.EXTRA_LOAN, l.id);
                startActivity(i);
            } else {
                String msg = st.settled() ? "Mark this loan as closed?"
                        : "They still owe " + Money.format(st.totalDue()) + ". Closing writes it off: it stops counting as money owed to you.";
                Ui.confirm(this, "Close loan", msg, "Close", () -> save(() -> {
                    l.closed = true;
                    Repository.of(getApplicationContext()).saveLoan(l);
                    return null;
                }, false));
            }
        });
    }
}
