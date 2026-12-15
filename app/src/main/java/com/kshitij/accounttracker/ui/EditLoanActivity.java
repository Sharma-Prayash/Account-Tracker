package com.kshitij.accounttracker.ui;

import android.text.InputType;

import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.LoanCalculator;
import com.kshitij.accounttracker.domain.Money;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Create or edit a loan you gave. */
public class EditLoanActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";
    public static final String EXTRA_PERSON = "person";

    private Loan loan;
    private boolean editing;
    private Long personId;
    private Long accountId;
    private LocalDate date = AppClock.today();
    private LocalDate due;

    @Override
    protected String screenTitle() {
        return getIntent().getLongExtra(EXTRA_ID, 0) != 0 ? "Edit loan" : "Lend money";
    }

    @Override
    protected boolean renderOnce() {
        return true;
    }

    @Override
    protected void render(Snapshot s) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        loan = id == 0 ? null : s.loanById.get(id);
        if (id != 0 && loan == null) {
            finish();
            return;
        }
        editing = loan != null;
        if (editing) {
            personId = loan.personId;
            if (loan.startDate != null) date = loan.startDate;
            due = loan.dueDate;
        } else {
            loan = new Loan();
            long p = getIntent().getLongExtra(EXTRA_PERSON, 0);
            if (p != 0) personId = p;
            if (!s.activeAccounts().isEmpty()) accountId = s.activeAccounts().get(0).id;
        }

        Form f = new Form(this, content);
        Form.Field person = f.picker("Lent to", v -> {});
        person.set(Pickers.personLabel(s, personId));
        if (!editing) {
            person.edit.setOnClickListener(v -> Pickers.person(this, s, pr -> {
                personId = pr.id;
                person.set(Pickers.personLabel(s, pr.id));
            }));
        }
        Form.Field title = f.text("What for (optional, e.g. bike repair)");
        title.set(loan.title);

        Form.Toggle when = null;
        Form.Field amountNow = null, acc = null;
        Form.Toggle fund = null;
        Form.Field opening;
        if (!editing) {
            f.section("Money given");
            when = f.toggle(null, "Giving it now", "Given before using the app");
            amountNow = f.amount("Amount", true);
            acc = f.picker("From account", v -> {});
            acc.set(Pickers.accountLabel(s, accountId));
            final Form.Field accF = acc;
            acc.edit.setOnClickListener(v -> Pickers.account(this, s, "From account", null, a -> {
                accountId = a.id;
                accF.set(Pickers.accountLabel(s, a.id));
            }));
            fund = f.toggle("From fund", Pickers.FUND_LABELS);
            opening = f.amount("Amount given earlier", true);
            f.help("\"Given before\" is owed to you but isn't taken from any account now: it left your account long ago.");
        } else {
            f.section("Money given earlier");
            opening = f.amount("Given before using the app", false);
            if (loan.openingPrincipal > 0) opening.set(Money.toInput(loan.openingPrincipal));
            f.help("Later amounts and repayments are separate entries. Edit them from the person's history.");
        }
        Form.Field dateF = f.picker(editing ? "Interest counted from" : "Date given", v -> {});
        dateF.set(Ui.date(date));
        dateF.edit.setOnClickListener(v -> Ui.pickDate(this, date, d -> {
            date = d;
            dateF.set(Ui.date(d));
        }));

        f.section("Interest");
        Form.Toggle interest = f.toggle(null, "None", "% / year", "% / month", "Fixed ₹");
        Form.Field rate = f.text("Interest rate %", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Form.Field fixed = f.amount("Extra amount they'll pay", false);
        f.help("Simple interest on what's still outstanding, counted daily. Repayments go to interest first, then principal.");
        if (Loan.INTEREST_SIMPLE.equals(loan.interestType)) {
            interest.select(loan.ratePerMonth ? 2 : 1);
            double pct = loan.ratePerMonth ? loan.rateBp / 1200.0 : loan.rateBp / 100.0;
            rate.set(new BigDecimal(pct).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
        } else if (Loan.INTEREST_FIXED.equals(loan.interestType)) {
            interest.select(3);
            fixed.set(Money.toInput(loan.fixedInterest));
        }
        Runnable vis = () -> {
            int i = interest.selected();
            rate.show(i == 1 || i == 2);
            fixed.show(i == 3);
        };
        interest.onChange(i -> vis.run());
        vis.run();

        Form.Field dueF = f.picker("Due back by (optional)", v -> {});
        dueF.set(due == null ? "" : Ui.date(due));
        dueF.edit.setOnClickListener(v -> Ui.pickDate(this, due == null ? AppClock.today().plusMonths(1) : due, d -> {
            due = d;
            dueF.set(Ui.date(d));
        }));
        Form.Field note = f.text("Note (optional)");
        if (loan.note != null) note.set(loan.note);
        Form.Switch closed = f.toggleSwitch("Closed", "Settled or written off; it no longer counts as owed to you.");
        closed.set(loan.closed);
        closed.show(editing);

        final Form.Toggle whenF = when, fundF = fund;
        final Form.Field amountNowF = amountNow, accF = acc;
        Runnable whenVis = () -> {
            if (whenF == null) return;
            boolean now = whenF.selected() == 0;
            amountNowF.show(now);
            accF.show(now);
            fundF.show(now);
            opening.show(!now);
        };
        if (when != null) when.onChange(i -> whenVis.run());
        whenVis.run();

        f.button(editing ? "Save changes" : "Save loan", true, v -> {
            if (personId == null) {
                person.error("Pick who you lent to");
                return;
            }
            long now = 0;
            long open;
            if (!editing && whenF.selected() == 0) {
                Long a = amountNowF.amount();
                if (a == null) return;
                if (a == 0) {
                    amountNowF.error("Enter the amount");
                    return;
                }
                if (accountId == null) {
                    accF.error("Pick an account");
                    return;
                }
                now = a;
                open = 0;
            } else {
                Long o = editing ? opening.amountOrZero() : opening.amount();
                if (o == null) return;
                if (!editing && o == 0) {
                    opening.error("Enter the amount");
                    return;
                }
                open = o;
            }
            int sel = interest.selected();
            String type = Loan.INTEREST_NONE;
            int bp = 0;
            long fixedAmt = 0;
            if (sel == 1 || sel == 2) {
                try {
                    double pct = Double.parseDouble(rate.text());
                    if (pct <= 0 || pct > (sel == 2 ? 20 : 100)) throw new NumberFormatException();
                    bp = LoanCalculator.toAnnualBp(pct, sel == 2);
                    type = Loan.INTEREST_SIMPLE;
                } catch (NumberFormatException e) {
                    rate.error(sel == 2 ? "Enter a monthly rate like 1.5" : "Enter a yearly rate like 12");
                    return;
                }
            } else if (sel == 3) {
                Long fx = fixed.amount();
                if (fx == null) return;
                type = Loan.INTEREST_FIXED;
                fixedAmt = fx;
            }
            if (due != null && due.isBefore(date)) {
                dueF.error("Must be after the date given");
                return;
            }
            loan.personId = personId;
            loan.title = title.text();
            loan.openingPrincipal = open;
            loan.interestType = type;
            loan.rateBp = bp;
            loan.ratePerMonth = sel == 2;
            loan.fixedInterest = fixedAmt;
            loan.startDate = date;
            loan.dueDate = due;
            loan.note = note.text().isEmpty() ? null : note.text();
            loan.closed = closed.on();
            final long amt = now;
            final Fund from = fundF == null ? Fund.MONTHLY : Pickers.fund(fundF.selected());
            save(() -> {
                Repository repo = Repository.of(getApplicationContext());
                if (editing) repo.saveLoan(loan);
                else repo.createLoan(loan, amt, accountId, from, date, loan.title.isEmpty() ? null : loan.title);
                return null;
            }, true);
        });

        if (editing) {
            f.dangerButton("Delete loan", v -> Bg.run(this, () -> Repository.of(getApplicationContext()).deleteLoan(loan), ok -> {
                if (ok) {
                    Ui.toast(this, "Deleted");
                    finish();
                } else {
                    Ui.info(this, "Can't delete", "This loan has entries (money given or repaid). Delete those entries first, "
                            + "or mark the loan as Closed.");
                }
            }));
        }
    }
}
