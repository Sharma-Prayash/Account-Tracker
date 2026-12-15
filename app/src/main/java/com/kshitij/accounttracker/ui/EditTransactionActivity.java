package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Loan;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Valuation;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.RolloverPlanner;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.domain.TxnValidator;

import java.text.DateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Add or edit any ledger entry. Every save and delete is validated by the repository (the same
 * rules as every other entry point), and if it changes a finished salary cycle, the effect on the
 * automatic move to Savings is shown first and applied only after you confirm.
 */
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
    private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private Txn txn;
    private boolean editing;
    private TxType type;
    private Long accountId;
    private Long toAccountId;
    private Long categoryId;
    private Long holdingId;
    private Long personId;
    private Long loanId;
    private LocalDate date = AppClock.today();
    private boolean adjustNegative;
    private boolean busy;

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
    private TextView dateHelp;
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
            if (txn.isRollover()) {
                renderRollover(s);
                return;
            }
        } else {
            txn = new Txn();
            String t = getIntent().getStringExtra(EXTRA_TYPE);
            type = t != null ? TxType.valueOf(t) : TxType.EXPENSE;
            long acc = getIntent().getLongExtra(EXTRA_ACCOUNT, 0);
            Account preset = acc != 0 ? s.accountById.get(acc) : null;
            if (preset != null && !preset.isClosed()) accountId = acc;
            else if (!s.activeAccounts().isEmpty()) accountId = s.activeAccounts().get(0).id;
            long to = getIntent().getLongExtra(EXTRA_TO_ACCOUNT, 0);
            if (to != 0) toAccountId = to;
            long h = getIntent().getLongExtra(EXTRA_HOLDING, 0);
            if (h != 0) {
                holdingId = h;
                Holding hold = s.holdingById.get(h);
                Account ha = hold != null && hold.accountId != null ? s.accountById.get(hold.accountId) : null;
                if (acc == 0 && ha != null && !ha.isClosed()) accountId = ha.id;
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

        if (editing && txn.has(Txn.FLAG_UNVERIFIED)) {
            Cards.warning(content, "Recorded automatically on its due date and not confirmed yet. Saving confirms it; "
                    + "if the payment didn't actually happen, delete it.");
        }
        if (editing && txn.has(Txn.FLAG_REVIEW_FUTURE)) {
            Cards.warning(content, "Dated after the day you upgraded: it counts only from its date. Check the date, then save.");
        }
        if (editing && txn.has(Txn.FLAG_REVIEW_LEGACY)) {
            Cards.warning(content, "An automatic entry from an older version that couldn't be classified. It's kept as an "
                    + "ordinary transfer. Saving marks it as reviewed.");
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
            Account ha = h.accountId != null ? s.accountById.get(h.accountId) : null;
            if (ha != null && !ha.isClosed() && !editing) {
                accountId = ha.id;
                account.set(Pickers.accountLabel(s, accountId));
            }
        }));
        holding.set(Pickers.holdingLabel(s, holdingId));

        dateField = f.picker("Date", v -> Ui.pickDate(this, date, d -> {
            date = d;
            dateField.set(Ui.date(d));
            dateField.error(null);
            updateDateHelp(s);
        }));
        dateField.set(Ui.date(date));
        dateHelp = f.help("");
        updateDateHelp(s);

        note = f.text("Note (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (editing && txn.note != null) note.set(txn.note);

        if (editing && txn.createdAt > 0) {
            f.help("Recorded " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(txn.createdAt)));
        }
        if (editing && txn.system) {
            f.help("This entry was created automatically (opening balance). You can still edit or delete it.");
        }
        if (editing && txn.recurringId != null) {
            f.help("Posted by a scheduled payment" + (txn.occurrenceDate != null ? " for its " + txn.occurrenceDate.format(LONG_DATE)
                    + " instalment" : "") + ". Editing it only changes this one entry.");
        }

        f.button(editing ? "Save changes" : "Save", true, v -> save(s));
        if (editing) f.dangerButton("Delete", v -> confirmDelete(s));
        updateVisibility(s);
    }

    /** The automatic end-of-cycle move: shown, never edited by hand. */
    private void renderRollover(Snapshot s) {
        Cards.Card c = Cards.add(content, "Automatic move to Savings", txn.cycleEnd == null ? null
                : "Cycle ending " + txn.cycleEnd.format(LONG_DATE), null);
        Cards.big(c.body, Money.format(txn.amount), 0);
        Cards.legend(c.body, 0, "Account", s.accountName(txn.accountId), 0);
        Cards.legend(c.body, 0, "From → to", "Monthly → Savings", 0);
        Cards.note(c.body, Repository.ROLLOVER_READ_ONLY);
        new Form(this, c.body).button("Move money from Savings to Monthly", false, v -> {
            Intent i = new Intent(this, EditTransactionActivity.class);
            i.putExtra(EXTRA_TYPE, TxType.TRANSFER.name());
            i.putExtra(EXTRA_ACCOUNT, txn.accountId);
            i.putExtra(EXTRA_TO_ACCOUNT, txn.accountId);
            i.putExtra(EXTRA_FUND, Fund.SAVINGS.name());
            i.putExtra(EXTRA_TO_FUND, Fund.MONTHLY.name());
            startActivity(i);
            finish();
        });
    }

    private void updateDateHelp(Snapshot s) {
        if (dateHelp == null) return;
        if (date.isAfter(s.today)) {
            dateHelp.setText("Planned: it won't change today's balances. It counts from " + date.format(LONG_DATE) + ".");
            dateHelp.setVisibility(View.VISIBLE);
        } else if (s.config.lastClosedEnd != null && s.config.sweeps() && !date.isAfter(s.config.lastClosedEnd)) {
            dateHelp.setText("This date is in a finished salary cycle. If the change affects what was moved to Savings, "
                    + "you'll see the correction before it's saved.");
            dateHelp.setVisibility(View.VISIBLE);
        } else {
            dateHelp.setVisibility(View.GONE);
        }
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
        transferHelp.setVisibility(transfer ? View.VISIBLE : View.GONE);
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
        if (busy) return;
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
        Txn t = txn.copy();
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
                t.toAccountId = toAccountId;
                t.toFund = Pickers.fund(toFund.selected());
                break;
            case INVEST:
            case REDEEM:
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
            case HOLD_RELEASE:
                t.personId = personId;
                if (type == TxType.HOLD_IN || type == TxType.HOLD_OUT) t.fund = Fund.HELD;
                break;
            default:
                break;
        }
        if (type == TxType.EXPENSE && t.fund == Fund.SAVINGS) {
            Ui.confirm(this, "Pay from Savings?", "This expense will reduce your savings, not this cycle's salary money.",
                    "Yes, from savings", () -> submit(t));
            return;
        }
        submit(t);
    }

    /** Validates in the repository first and shows any effect on finished cycles before saving. */
    private void submit(Txn t) {
        if (busy) return;
        busy = true;
        Context app = getApplicationContext();
        Bg.run(this, () -> Repository.of(app).previewSave(t), changes -> {
            busy = false;
            if (changes.isEmpty()) {
                persist(t);
            } else {
                confirmRepair("Save and recalculate?", changes, "Save", () -> persist(t));
            }
        }, e -> {
            busy = false;
            showProblem(e);
        });
    }

    private void persist(Txn t) {
        boolean flow = (t.type == TxType.INVEST || t.type == TxType.REDEEM) && t.holdingId != null;
        boolean moved = flowMoved(t);
        // R16: a before/after answer belongs to the day and investment it was given for.
        if (moved) t.flags &= ~Txn.ORDER_FLAGS;
        // R10: a withdrawal from an investment asks what's left, so its value is never guessed by
        // subtracting the withdrawal from an older value (which a gain in between makes negative).
        if (t.type == TxType.REDEEM && t.holdingId != null && withdrawalChanged(t)) {
            askWhatsLeft(t);
            return;
        }
        // R16: on a day with a withdrawal whose remainder was entered, ask where this one falls.
        if (flow && moved) {
            Valuation linked = sameDayWithdrawalValue(t);
            if (linked != null) {
                askOrder(t, linked);
                return;
            }
        }
        persist(t, null);
    }

    /** New, or moved to another day / investment / kind. */
    private boolean flowMoved(Txn t) {
        if (!editing) return true;
        return txn.type != t.type || !txn.date.equals(t.date) || txn.holdingId == null || !txn.holdingId.equals(t.holdingId);
    }

    /** A value entered with ANOTHER withdrawal from this investment on the same day, or null. */
    private Valuation sameDayWithdrawalValue(Txn t) {
        if (snap == null) return null;
        Valuation found = null;
        for (Valuation v : snap.valuationsOf(t.holdingId)) {
            if (v.txnId != null && v.txnId != t.id && v.date.equals(t.date)) found = v;
        }
        return found;
    }

    private Txn txnById(long id) {
        if (snap == null) return null;
        for (Txn x : snap.txns) if (x.id == id) return x;
        return null;
    }

    /** How many other entries this investment has on the withdrawal's day. */
    private int sameDayOtherFlows(Txn t) {
        if (snap == null) return 0;
        int n = 0;
        for (Txn x : snap.txns) {
            if (x.id != t.id && x.holdingId != null && x.holdingId.equals(t.holdingId) && x.date.equals(t.date)
                    && (x.type == TxType.INVEST || x.type == TxType.REDEEM)) n++;
        }
        return n;
    }

    private void askOrder(Txn t, Valuation linked) {
        Txn wd = txnById(linked.txnId);
        String what = wd == null ? "a withdrawal" : "a withdrawal of " + Money.format(wd.amount);
        new SecureDialogBuilder(this)
                .setTitle("Before or after the withdrawal?")
                .setMessage("On " + Ui.date(t.date) + " you also recorded " + what + " from " + holdingName(t.holdingId)
                        + ", with what was left right after it.\n\nDid this " + (t.type == TxType.INVEST ? "investment" : "withdrawal")
                        + " happen before or after that?\n\nBefore: it's already included in what was left.\nAfter: it's "
                        + "added on top of it.")
                .setPositiveButton("After", (d, b) -> {
                    t.flags = (t.flags & ~Txn.ORDER_FLAGS) | Txn.FLAG_AFTER_SAME_DAY_VALUE;
                    persist(t, null);
                })
                .setNegativeButton("Before", (d, b) -> {
                    t.flags = (t.flags & ~Txn.ORDER_FLAGS) | Txn.FLAG_BEFORE_SAME_DAY_VALUE;
                    persist(t, null);
                })
                .setNeutralButton("Cancel", null)
                .show();
    }

    /** R16: with other entries that day, ask whether they came before or after this withdrawal. */
    private void finishWithdrawal(Txn t, Repository.AfterWithdrawal after) {
        int others = sameDayOtherFlows(t);
        if (others == 0) {
            persist(t, after);
            return;
        }
        new SecureDialogBuilder(this)
                .setTitle("The other " + (others == 1 ? "entry" : "entries") + " that day")
                .setMessage(holdingName(t.holdingId) + " has " + others + " other " + (others == 1 ? "entry" : "entries")
                        + " on " + Ui.date(t.date) + ". Did " + (others == 1 ? "it" : "they") + " happen before or after this "
                        + "withdrawal?\n\nBefore: already included in what's left.\nAfter: added on top of it.")
                .setPositiveButton("After", (d, b) -> persist(t, after.withOthersBefore(false)))
                .setNegativeButton("Before", (d, b) -> persist(t, after.withOthersBefore(true)))
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void persist(Txn t, Repository.AfterWithdrawal after) {
        save(() -> {
            Repository.of(getApplicationContext()).saveTxn(t, after);
            return null;
        }, true, this::showProblem);
    }

    /** New, or its amount / date / investment changed (otherwise the value entered with it stays). */
    private boolean withdrawalChanged(Txn t) {
        if (!editing) return true;
        return txn.type != TxType.REDEEM || txn.amount != t.amount || !txn.date.equals(t.date)
                || txn.holdingId == null || !txn.holdingId.equals(t.holdingId);
    }

    private String holdingName(Long id) {
        Holding h = snap == null || id == null ? null : snap.holdingById.get(id);
        return h == null ? "this investment" : h.name;
    }

    private void askWhatsLeft(Txn t) {
        new SecureDialogBuilder(this)
                .setTitle("Did you withdraw everything?")
                .setMessage(Money.format(t.amount) + " from " + holdingName(t.holdingId) + " on " + Ui.date(t.date) + ".\n\n"
                        + "Everything: nothing is left right after it, and the gain is what you got out minus what you put "
                        + "in. Money added later (even the same day) counts on top. Earlier values stay in its history.\n\n"
                        + "Only part: you can enter what's left, or say you don't know.")
                .setPositiveButton("Everything", (d, w) -> finishWithdrawal(t, Repository.AfterWithdrawal.all()))
                .setNegativeButton("Only part", (d, w) -> askRemaining(t))
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void askRemaining(Txn t) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, 0, p, 0);
        Form f = new Form(this, box);
        f.help("What is the rest of " + holdingName(t.holdingId) + " worth right after this withdrawal on "
                + Ui.date(t.date) + "? Check your MF app / passbook.");
        Form.Field left = f.amount("Value left", false);
        f.help("If you don't know, it's kept as \"value unknown\": estimated from an earlier value you entered when "
                + "that's possible, otherwise left out of totals (with no gain shown) until you enter a value.");
        AlertDialog dlg = new SecureDialogBuilder(this)
                .setTitle("What's left?")
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton("I don't know", (d, w) -> finishWithdrawal(t, Repository.AfterWithdrawal.partial(null)))
                .setNeutralButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Long amt = left.amount();
            if (amt == null) return;
            dlg.dismiss();
            finishWithdrawal(t, Repository.AfterWithdrawal.partial(amt));
        }));
        dlg.show();
    }

    private void confirmDelete(Snapshot s) {
        if (busy) return;
        busy = true;
        Context app = getApplicationContext();
        long id = txn.id;
        Bg.run(this, () -> Repository.of(app).previewDelete(id), changes -> {
            busy = false;
            Runnable doDelete = () -> save(() -> {
                Repository.of(app).deleteTxn(id);
                return null;
            }, true, e -> Ui.info(this, "Can't delete this entry", String.valueOf(e.getMessage())));
            if (changes.isEmpty()) {
                Ui.confirm(this, "Delete this entry?", "Balances will be recalculated as if it never happened.", "Delete", doDelete);
            } else {
                confirmRepair("Delete and recalculate?", changes, "Delete", doDelete);
            }
        }, e -> {
            busy = false;
            Ui.info(this, "Can't delete this entry", String.valueOf(e.getMessage()));
        });
    }

    /** Lists how the automatic end-of-cycle moves will change. Cancel leaves everything as it is. */
    private void confirmRepair(String title, List<RolloverPlanner.Change> changes, String yes, Runnable onYes) {
        StringBuilder msg = new StringBuilder("This changes a finished salary cycle, so the unspent money moved to Savings "
                + "at its end will be corrected:\n");
        for (RolloverPlanner.Change c : changes) {
            msg.append("\n• Cycle ending ").append(c.cycleEnd.format(LONG_DATE)).append(", ")
                    .append(snap != null ? snap.accountName(c.accountId) : "account").append(": ");
            if (c.isAdd()) msg.append("new move of ").append(Money.format(c.newAmount));
            else if (c.isRemove()) msg.append(Money.format(c.oldAmount)).append(" → no move");
            else msg.append(Money.format(c.oldAmount)).append(" → ").append(Money.format(c.newAmount));
        }
        msg.append("\n\nYour own transfers are never changed. Cancel leaves both your entry and the moves untouched.");
        new SecureDialogBuilder(this)
                .setTitle(title)
                .setMessage(msg.toString())
                .setPositiveButton(yes, (d, w) -> onYes.run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Puts a rejected write's message on the field it concerns. */
    private void showProblem(Exception e) {
        if (!(e instanceof TxnValidator.Problem)) {
            Ui.info(this, "Couldn't save", String.valueOf(e.getMessage()));
            return;
        }
        TxnValidator.Problem p = (TxnValidator.Problem) e;
        Form.Field target;
        switch (p.field) {
            case TxnValidator.Problem.AMOUNT:
                target = amount;
                break;
            case TxnValidator.Problem.ACCOUNT:
                target = account;
                break;
            case TxnValidator.Problem.TO_ACCOUNT:
                target = toAccount;
                break;
            case TxnValidator.Problem.PERSON:
                target = person;
                break;
            case TxnValidator.Problem.LOAN:
                target = loan;
                break;
            case TxnValidator.Problem.HOLDING:
                target = holding;
                break;
            case TxnValidator.Problem.DATE:
                target = dateField;
                break;
            default:
                target = null;
        }
        if (target != null && target.layout.getVisibility() == View.VISIBLE) {
            target.error(p.getMessage());
        } else {
            Ui.info(this, "Couldn't save", p.getMessage());
        }
    }
}
