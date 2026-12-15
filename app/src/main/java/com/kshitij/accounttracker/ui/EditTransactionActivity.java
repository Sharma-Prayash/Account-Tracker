package com.kshitij.accounttracker.ui;

import android.content.Intent;
import android.text.InputType;
import android.widget.TextView;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.text.DateFormat;
import java.time.LocalDate;
import java.util.Date;

/** Add or edit any ledger entry. */
public class EditTransactionActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";
    public static final String EXTRA_TYPE = "type";
    public static final String EXTRA_ACCOUNT = "account";
    public static final String EXTRA_TO_ACCOUNT = "toAccount";
    public static final String EXTRA_FUND = "fund";
    public static final String EXTRA_TO_FUND = "toFund";
    public static final String EXTRA_HOLDING = "holding";
    public static final String EXTRA_PERSON = "person";
    public static final String EXTRA_LOAN = "loan";

    private static final TxType[] TOGGLE_TYPES = {TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER, TxType.INVEST};

    private Txn txn;
    private Txn original;
    private boolean editing;
    private TxType type;
    private Long accountId;
    private Long toAccountId;
    private Long categoryId;
    private Long holdingId;
    private Long personId;
    private Long loanId;
    private LocalDate date = LocalDate.now();
    private boolean adjustNegative;

    private Form.Toggle typeToggle;
    private Form.Field amount;
    private Form.Field account;
    private Form.Toggle fund;
    private Form.Field category;
    private Form.Field toAccount;
    private Form.Toggle toFund;
    private Form.Field holding;
    private Form.Field person;
    private Form.Field loan;
    private Form.Field dateField;
    private Form.Field note;
    private Form.Toggle adjustSign;
    private TextView transferHelp;

    @Override
    protected String screenTitle() {
        return getIntent().getLongExtra(EXTRA_ID, 0) != 0 ? "Edit transaction" : "New transaction";
    }

    @Override
    protected boolean renderOnce() {
        return true;
    }

    private static boolean special(TxType t) {
        return t == TxType.REDEEM || t == TxType.ADJUST || t.isLending() || t.isHolding();
    }

    private static String specialTitle(TxType t) {
        switch (t) {
            case REDEEM:
                return "Withdrawal from an investment";
            case ADJUST:
                return "Balance adjustment";
            case LEND:
                return "Money lent";
            case LEND_RETURN:
                return "Repayment received";
            case HOLD_IN:
                return "Received someone's money (kept in your account)";
            case HOLD_OUT:
                return "Gave back / paid out of someone's money";
            case HOLD_MARK:
                return "Part of your balance is someone else's";
            case HOLD_RELEASE:
                return "Someone's money becomes yours";
            default:
                return t.label;
        }
    }

    @Override
    protected void render(Snapshot s) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        if (id != 0) {
            for (Txn t : s.txns) if (t.id == id) txn = t.copy();
            if (txn == null) {
                Ui.toast(this, "This entry no longer exists.");
                finish();
                return;
            }
            original = txn.copy();
            editing = true;
            type = txn.type;
            accountId = txn.accountId;
            toAccountId = txn.toAccountId;
            categoryId = txn.categoryId;
            holdingId = txn.holdingId;
            personId = txn.personId;
            loanId = txn.loanId;
            date = txn.date;
            adjustNegative = txn.amount < 0;
        } else {
            txn = new Txn();
            String t = getIntent().getStringExtra(EXTRA_TYPE);
            type = t != null ? TxType.valueOf(t) : TxType.EXPENSE;
            long acc = getIntent().getLongExtra(EXTRA_ACCOUNT, 0);
            if (acc != 0) accountId = acc;
            else if (!s.activeAccounts().isEmpty()) accountId = s.activeAccounts().get(0).id;
            long to = getIntent().getLongExtra(EXTRA_TO_ACCOUNT, 0);
            if (to != 0) toAccountId = to;
            long h = getIntent().getLongExtra(EXTRA_HOLDING, 0);
            if (h != 0) {
                holdingId = h;
                Holding hold = s.holdingById.get(h);
                if (acc == 0 && hold != null && hold.accountId != null) accountId = hold.accountId;
            }
            long p = getIntent().getLongExtra(EXTRA_PERSON, 0);
            if (p != 0) personId = p;
            long l = getIntent().getLongExtra(EXTRA_LOAN, 0);
            if (l != 0 && s.loanById.get(l) != null) {
                loanId = l;
                personId = s.loanById.get(l).personId;
            }
        }

        if (s.activeAccounts().isEmpty() && !editing) {
            Cards.Card e = Cards.add(content, "Add an account first", null, null);
            Cards.note(e.body, "Transactions belong to an account (bank, card, cash, wallet).");
            new Form(this, e.body).button("Add account", true, v -> {
                startActivity(new Intent(this, EditAccountActivity.class));
                finish();
            });
            return;
        }

        Form f = new Form(this, content);
        if (special(type)) {
            f.section(specialTitle(type));
            if (type == TxType.ADJUST) {
                adjustSign = f.toggle(null, "Add to balance", "Subtract from balance");
                adjustSign.select(adjustNegative ? 1 : 0);
            }
        } else {
            typeToggle = f.toggle(null, "Expense", "Income", "Transfer", "Invest");
            typeToggle.select(indexOf(type));
            typeToggle.onChange(i -> {
                type = TOGGLE_TYPES[i];
                Category k = s.category(categoryId);
                if (k != null && k.kind != type) {
                    categoryId = null;
                    category.set("");
                }
                updateVisibility(s);
            });
        }

        amount = f.amount("Amount", true);
        if (editing) amount.set(Money.toInput(txn.amount));

        person = f.picker("Person", v -> Pickers.person(this, s, p -> {
            personId = p.id;
            person.set(Pickers.personLabel(s, p.id));
        }));
        person.set(Pickers.personLabel(s, personId));
        loan = f.picker("Loan", v -> Pickers.loan(this, s, personId, l -> {
            loanId = l.id;
            personId = l.personId;
            loan.set(Pickers.loanLabel(s, l.id));
        }));
        loan.set(Pickers.loanLabel(s, loanId));

        account = f.picker("Account", v -> Pickers.account(this, s, "Account", null, a -> {
            accountId = a.id;
            account.set(Pickers.accountLabel(s, a.id));
        }));
        account.set(Pickers.accountLabel(s, accountId));

        fund = f.toggle("Pay from", Pickers.FUND_LABELS);
        Fund initialFund = editing ? txn.fund : fundExtra(EXTRA_FUND, type == TxType.HOLD_MARK ? Fund.SAVINGS : Fund.MONTHLY);
        fund.select(initialFund.isMine() ? initialFund.ordinal() : 0);

        category = f.picker("Category", v -> Pickers.category(this, s, type == TxType.INCOME ? TxType.INCOME : TxType.EXPENSE, false, k -> {
            categoryId = k.id;
            category.set(Pickers.categoryLabel(s, k.id));
            if (s.salaryCategoryIds.contains(k.id)) fund.select(Fund.MONTHLY.ordinal());
        }));
        category.set(Pickers.categoryLabel(s, categoryId));

        toAccount = f.picker("To account", v -> Pickers.account(this, s, "To account", null, a -> {
            toAccountId = a.id;
            toAccount.set(Pickers.accountLabel(s, a.id));
        }));
        if (toAccountId == null && !editing && accountId != null) toAccountId = accountId;
        toAccount.set(Pickers.accountLabel(s, toAccountId));
        toFund = f.toggle("Into fund", Pickers.FUND_LABELS);
        Fund initialTo = editing && txn.toFund != null ? txn.toFund : fundExtra(EXTRA_TO_FUND, Fund.SAVINGS);
        toFund.select(initialTo.isMine() ? initialTo.ordinal() : 1);
        transferHelp = f.help("Same account + different fund moves money inside one account, e.g. Monthly → Savings. "
                + "Paying a credit-card bill is a transfer from your bank to the card.");

        holding = f.picker("Investment", v -> Pickers.holding(this, s, h -> {
            holdingId = h.id;
            holding.set(Pickers.holdingLabel(s, h.id));
            if (h.accountId != null && !editing) {
                accountId = h.accountId;
                account.set(Pickers.accountLabel(s, accountId));
            }
        }));
        holding.set(Pickers.holdingLabel(s, holdingId));

        dateField = f.picker("Date", v -> Ui.pickDate(this, date, d -> {
            date = d;
            dateField.set(Ui.date(d));
        }));
        dateField.set(Ui.date(date));

        note = f.text("Note (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (editing && txn.note != null) note.set(txn.note);

        if (editing && txn.createdAt > 0) {
            f.help("Recorded " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(txn.createdAt)));
        }
        if (editing && txn.system) {
            f.help("This entry was created automatically (opening balance or cycle rollover). You can still edit or delete it.");
        }
        if (editing && txn.recurringId != null) {
            f.help("Posted by a scheduled payment. Editing it only changes this one entry.");
        }

        f.button(editing ? "Save changes" : "Save", true, v -> save(s));
        if (editing) {
            f.dangerButton("Delete", v -> {
                String err = heldViolation(s, null);
                if (err != null) {
                    Ui.info(this, "Can't delete this entry", err);
                    return;
                }
                Ui.confirm(this, "Delete this entry?",
                        "Balances will be recalculated as if it never happened.", "Delete",
                        () -> save(() -> {
                            Repository.of(getApplicationContext()).deleteTxn(txn);
                            return null;
                        }, true));
            });
        }
        updateVisibility(s);
    }

    private Fund fundExtra(String key, Fund def) {
        String v = getIntent().getStringExtra(key);
        return v == null ? def : Fund.valueOf(v);
    }

    private static int indexOf(TxType t) {
        for (int i = 0; i < TOGGLE_TYPES.length; i++) if (TOGGLE_TYPES[i] == t) return i;
        return 0;
    }

    private void updateVisibility(Snapshot s) {
        boolean cat = type == TxType.EXPENSE || type == TxType.INCOME;
        boolean transfer = type == TxType.TRANSFER;
        boolean inv = type == TxType.INVEST || type == TxType.REDEEM;
        category.show(cat);
        category.layout.setHint(type == TxType.INCOME ? "Income category" : "Category");
        toAccount.show(transfer);
        toFund.show(transfer);
        transferHelp.setVisibility(transfer ? android.view.View.VISIBLE : android.view.View.GONE);
        holding.show(inv);
        person.show(type.isHolding());
        loan.show(type.isLending());
        fund.show(!(type == TxType.HOLD_IN || type == TxType.HOLD_OUT));
        account.layout.setHint(transfer ? "From account" : "Account");
        TextView fundLabel = (TextView) ((android.widget.LinearLayout) fund.root).getChildAt(0);
        switch (type) {
            case INCOME:
                fundLabel.setText("Add to");
                break;
            case REDEEM:
            case LEND_RETURN:
            case HOLD_RELEASE:
                fundLabel.setText("Into your fund");
                break;
            case TRANSFER:
            case INVEST:
            case LEND:
                fundLabel.setText("From fund");
                break;
            case HOLD_MARK:
                fundLabel.setText("Taken from your fund");
                break;
            case ADJUST:
                fundLabel.setText("Fund");
                break;
            default:
                fundLabel.setText("Pay from");
        }
    }

    private void save(Snapshot s) {
        Long amt = amount.amount();
        if (amt == null) return;
        if (amt == 0) {
            amount.error("Amount must be more than zero");
            return;
        }
        if (accountId == null || s.accountById.get(accountId) == null) {
            account.error("Pick an account");
            return;
        }
        account.error(null);
        Txn t = txn;
        t.type = type;
        t.amount = type == TxType.ADJUST && adjustSign != null && adjustSign.selected() == 1 ? -amt : amt;
        t.accountId = accountId;
        t.fund = Pickers.fund(fund.selected());
        t.date = date;
        t.note = note.text().isEmpty() ? null : note.text();
        t.categoryId = null;
        t.toAccountId = null;
        t.toFund = null;
        t.holdingId = null;
        t.personId = null;
        t.loanId = null;
        switch (type) {
            case EXPENSE:
            case INCOME:
                if (categoryId == null) {
                    category.error("Pick a category");
                    return;
                }
                t.categoryId = categoryId;
                break;
            case TRANSFER:
                if (toAccountId == null) {
                    toAccount.error("Pick where the money goes");
                    return;
                }
                Fund tf = Pickers.fund(toFund.selected());
                if (toAccountId.equals(accountId) && tf == t.fund) {
                    toAccount.error("Choose a different account or fund");
                    return;
                }
                t.toAccountId = toAccountId;
                t.toFund = tf;
                break;
            case INVEST:
            case REDEEM:
                if (holdingId == null) {
                    holding.error("Pick an investment");
                    return;
                }
                t.holdingId = holdingId;
                break;
            case LEND:
            case LEND_RETURN: {
                Loan l = loanId == null ? null : s.loanById.get(loanId);
                if (l == null) {
                    loan.error("Pick the loan");
                    return;
                }
                t.loanId = l.id;
                t.personId = l.personId;
                break;
            }
            case HOLD_IN:
            case HOLD_OUT:
            case HOLD_MARK:
            case HOLD_RELEASE: {
                if (personId == null || s.personById.get(personId) == null) {
                    person.error("Pick whose money it is");
                    return;
                }
                t.personId = personId;
                if (type == TxType.HOLD_IN || type == TxType.HOLD_OUT) t.fund = Fund.HELD;
                String err = heldViolation(s, t);
                if (err != null) {
                    amount.error(err);
                    return;
                }
                break;
            }
            default:
                break;
        }
        Account a = s.accountById.get(accountId);
        if (type == TxType.EXPENSE && t.fund == Fund.SAVINGS && a != null) {
            Ui.confirm(this, "Pay from Savings?", "This expense will reduce your savings, not this cycle's salary money.",
                    "Yes, from savings", () -> persist(t));
            return;
        }
        persist(t);
    }

    /**
     * Checks that saving {@code after} (or deleting the entry, when {@code after} is null) never
     * leaves a person's money in an account below zero. Both the original (person, account) and
     * the new one are checked, so lowering, moving or deleting an earlier "received" entry after
     * money was already paid out is caught too.
     *
     * @return an error message, or null if the change is fine
     */
    private String heldViolation(Snapshot s, Txn after) {
        long origEffect = original != null ? Snapshot.heldEffect(original) : 0;
        Long origPerson = original != null ? original.personId : null;
        long origAccount = original != null ? original.accountId : -1;
        long newEffect = after != null ? Snapshot.heldEffect(after) : 0;
        boolean samePair = after != null && origPerson != null && origPerson.equals(after.personId)
                && after.accountId == origAccount;

        if (origPerson != null && origEffect != 0) {
            long v = s.heldFor(origPerson, origAccount) - origEffect + (samePair ? newEffect : 0);
            if (v < 0) {
                return "Some of " + s.personName(origPerson) + "'s money in " + s.accountName(origAccount)
                        + " has already been paid out. This change would leave " + Money.format(v)
                        + ". Edit or delete the later payout first.";
            }
        }
        if (after != null && after.personId != null && newEffect != 0 && !samePair) {
            long v = s.heldFor(after.personId, after.accountId) + newEffect;
            if (v < 0) {
                return "You hold only " + Money.format(Math.max(0, v - newEffect)) + " of "
                        + s.personName(after.personId) + "'s money in this account";
            }
        }
        if (after != null && samePair && newEffect < 0 && origEffect == 0) {
            long v = s.heldFor(after.personId, after.accountId) + newEffect;
            if (v < 0) {
                return "You hold only " + Money.format(Math.max(0, v - newEffect)) + " of "
                        + s.personName(after.personId) + "'s money in this account";
            }
        }
        return null;
    }

    private void persist(Txn t) {
        save(() -> {
            Repository.of(getApplicationContext()).saveTxn(t);
            return null;
        }, true);
    }
}
