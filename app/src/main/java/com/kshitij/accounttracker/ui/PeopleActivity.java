package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Person;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.LoanCalculator;
import com.kshitij.accounttracker.domain.Money;

import java.util.function.Consumer;

/** Everyone you've lent to or whose money you hold. */
public class PeopleActivity extends ScrollActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fab.setVisibility(View.VISIBLE);
        fab.setOnClickListener(v -> editPerson(this, null, p -> {
            Intent i = new Intent(this, PersonDetailActivity.class);
            i.putExtra(PersonDetailActivity.EXTRA_ID, p.id);
            startActivity(i);
        }));
    }

    @Override
    protected String screenTitle() {
        return "People & loans";
    }

    @Override
    protected void render(Snapshot s) {
        long owed = 0, interestEarned = 0, interestDue = 0;
        for (Loan l : s.loans) {
            LoanCalculator.Status st = s.loanStatus(l);
            interestEarned += st.interestReceived;
            if (l.closed) continue;
            owed += st.totalDue();
            interestDue += st.interestDue;
        }
        long held = s.ledger.fundTotal(Fund.HELD);
        Cards.Card sum = Cards.add(content, "Summary", null, null);
        Cards.legend(sum.body, Palette.ORANGE, "Others owe you", Money.format(owed), 0);
        if (interestDue > 0) Cards.legend(sum.body, 0, "  of which interest", Money.format(interestDue), 0);
        if (interestEarned > 0) Cards.legend(sum.body, 0, "Interest received so far", Money.format(interestEarned), Ui.color(this, R.color.income));
        Cards.legend(sum.body, Palette.TEAL, "Others' money in your accounts", Money.format(held), 0);
        Cards.note(sum.body, "Money you hold for others stays inside your account totals but is never counted as yours.");

        Cards.Card list = Cards.add(content, "People", null, null);
        Cards.Card archived = null;
        boolean any = false;
        for (Person p : s.persons) {
            LinearLayout parent;
            if (p.archived) {
                if (archived == null) archived = Cards.add(content, "Archived", null, null);
                parent = archived.body;
            } else {
                parent = list.body;
                any = true;
            }
            row(parent, s, p);
        }
        if (!any) {
            Cards.note(list.body, "Tap + to add a friend, relative or anyone else. Then:\n"
                    + "• Lend money (with or without interest) and record repayments.\n"
                    + "• Track money of theirs that sits in your account, separately from your own.");
        }
    }

    static void row(LinearLayout parent, Snapshot s, Person p) {
        Context c = parent.getContext();
        long owes = s.owedBy(p.id);
        long held = s.heldFor(p.id, null);
        StringBuilder sub = new StringBuilder();
        if (owes > 0) sub.append("Owes you ").append(Money.format(owes));
        if (held != 0) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("You hold ").append(Money.format(held));
        }
        if (sub.length() == 0) sub.append("All settled");
        Cards.Row r = Cards.row(parent, p.emoji != null ? p.emoji : "🙂", Palette.forIndex(p.id), p.name, sub.toString(),
                owes > 0 ? Money.format(owes) : held != 0 ? Money.format(held) : "", owes > 0 ? Ui.color(c, R.color.income) : 0, v -> {
                    Intent i = new Intent(c, PersonDetailActivity.class);
                    i.putExtra(PersonDetailActivity.EXTRA_ID, p.id);
                    c.startActivity(i);
                });
        if (p.archived) r.root.setAlpha(0.6f);
    }

    /** Add (existing == null) or edit a person. Calls back on the UI thread after saving. */
    static void editPerson(ScrollActivity a, Person existing, Consumer<Person> saved) {
        boolean editing = existing != null;
        Person p = editing ? existing : new Person();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(a, 20);
        box.setPadding(pad, 0, pad, 0);
        Form f = new Form(a, box);
        Form.Field name = f.text("Name", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        if (editing) name.set(p.name);
        Form.Field emoji = f.text("Icon (emoji, optional)", InputType.TYPE_CLASS_TEXT);
        if (p.emoji != null) emoji.set(p.emoji);
        Form.Field note = f.text("Note (optional, e.g. college friend)");
        if (p.note != null) note.set(p.note);
        Form.Switch arch = null;
        if (editing) {
            arch = f.toggleSwitch("Archived", "Hidden from pickers; history is kept.");
            arch.set(p.archived);
        }
        final Form.Switch fa = arch;
        AlertDialog dlg = new SecureDialogBuilder(a)
                .setTitle(editing ? "Edit person" : "Add person")
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (name.text().isEmpty() || name.text().length() > 60) {
                name.error("1–60 characters");
                return;
            }
            if (emoji.text().length() > 8) {
                emoji.error("One emoji, please");
                return;
            }
            p.name = name.text();
            p.emoji = emoji.text().isEmpty() ? null : emoji.text();
            p.note = note.text().isEmpty() ? null : note.text();
            if (fa != null) p.archived = fa.on();
            dlg.dismiss();
            Bg.run(a, () -> Repository.of(a.getApplicationContext()).savePerson(p), id -> {
                if (saved != null) saved.accept(p);
                else a.reload();
            });
        }));
        dlg.show();
    }
}
