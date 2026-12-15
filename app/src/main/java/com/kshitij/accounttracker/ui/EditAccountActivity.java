package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.text.InputType;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.domain.AccountType;
import com.kshitij.accounttracker.domain.Money;

public class EditAccountActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";

    private Account account;
    private boolean editing;
    private AccountType type = AccountType.BANK;
    private boolean emojiTouched;

    @Override
    protected String screenTitle() {
        return getIntent().getLongExtra(EXTRA_ID, 0) != 0 ? "Edit account" : "New account";
    }

    @Override
    protected boolean renderOnce() {
        return true;
    }

    @Override
    protected void render(Snapshot s) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        if (id != 0) {
            account = s.accountById.get(id);
            if (account == null) {
                finish();
                return;
            }
            editing = true;
            type = account.type;
            emojiTouched = true;
        } else {
            account = new Account();
            account.sortOrder = s.accounts.size();
        }

        Form f = new Form(this, content);
        Form.Field name = f.text("Account name (e.g. HDFC Salary)");
        if (editing) name.set(account.name);

        Form.Field emoji = f.text("Icon (any emoji)", InputType.TYPE_CLASS_TEXT);
        emoji.set(account.emoji != null ? account.emoji : type.emoji);
        emoji.edit.setOnFocusChangeListener((v, has) -> {
            if (has) emojiTouched = true;
        });

        Form.Field typeField = f.picker("Type", null);
        typeField.set(type.label);
        typeField.edit.setOnClickListener(v -> {
            AccountType[] all = AccountType.values();
            CharSequence[] items = new CharSequence[all.length];
            for (int i = 0; i < all.length; i++) items[i] = all[i].emoji + "  " + all[i].label;
            Ui.pick(this, "Account type", items, w -> {
                type = all[w];
                typeField.set(type.label);
                if (!emojiTouched) emoji.set(type.emoji);
            });
        });

        f.section("Colour");
        Pickers.ColorRow color = Pickers.colors(content, account.color != 0 ? account.color : Palette.forIndex(s.accounts.size()), null);

        Form.Field monthly = null, savings = null, reserve = null, owed = null;
        if (!editing) {
            f.section("What's in it right now");
            f.help("Split today's balance. Only the Monthly part is treated as this cycle's spending money; "
                    + "Savings and the Invest reserve stay separate even though they're in the same account.");
            monthly = f.amount("Monthly money (this cycle's salary left)", false);
            savings = f.amount("Savings", false);
            reserve = f.amount("Invest reserve (kept for investing)", false);
            owed = f.amount("Amount you owe on this card", false);
            f.help("Leave blank for 0. You can correct these later from the account page.");
        }
        final Form.Field fm = monthly, fs = savings, fr = reserve, fo = owed;
        Runnable typeVisibility = () -> {
            if (fm == null) return;
            boolean card = type == AccountType.CARD;
            fm.show(!card);
            fs.show(!card);
            fr.show(!card);
            fo.show(card);
        };
        typeVisibility.run();
        typeField.edit.setOnClickListener(v -> {
            AccountType[] all = AccountType.values();
            CharSequence[] items = new CharSequence[all.length];
            for (int i = 0; i < all.length; i++) items[i] = all[i].emoji + "  " + all[i].label;
            Ui.pick(this, "Account type", items, w -> {
                type = all[w];
                typeField.set(type.label);
                if (!emojiTouched) emoji.set(type.emoji);
                typeVisibility.run();
            });
        });

        Form.Switch archived = null;
        if (editing) {
            archived = f.toggleSwitch("Archived", "Hidden from the dashboard and pickers. History is kept.");
            archived.set(account.archived);
        }
        final Form.Switch farch = archived;

        f.button(editing ? "Save changes" : "Create account", true, v -> {
            if (name.text().isEmpty()) {
                name.error("Give it a name");
                return;
            }
            if (name.text().length() > 40) {
                name.error("Keep it under 40 characters");
                return;
            }
            String e = emoji.text();
            if (e.length() > 8) {
                emoji.error("One emoji, please");
                return;
            }
            account.name = name.text();
            account.type = type;
            account.emoji = e.isEmpty() ? type.emoji : e;
            account.color = color.selected();
            if (farch != null) account.archived = farch.on();
            if (editing) {
                save(() -> {
                    Repository.of(getApplicationContext()).updateAccount(account);
                    return null;
                }, true);
                return;
            }
            long m, sv, r;
            if (type == AccountType.CARD) {
                Long o = fo.amountOrZero();
                if (o == null) return;
                m = -o;
                sv = 0;
                r = 0;
            } else {
                Long a = fm.amountOrZero(), b = fs.amountOrZero(), c = fr.amountOrZero();
                if (a == null || b == null || c == null) return;
                m = a;
                sv = b;
                r = c;
            }
            save(() -> Repository.of(getApplicationContext()).createAccount(account, m, sv, r), true);
        });

        if (editing) {
            if (account.isClosed()) {
                f.help("Closed on " + Ui.date(account.closedOn) + ". Its history stays searchable; it takes no new entries.");
                Context app = getApplicationContext();
                f.button("Reopen account", false, v -> Bg.run(this, () -> Repository.of(app).reopenAccount(account.id), changes -> {
                    // A Savings correction that was waiting for this account (R8) is applied on reopening.
                    if (!changes.isEmpty()) {
                        Ui.toast(app, "Reopened. A waiting Savings correction was applied: check each fund's balance "
                                + "before closing it again.");
                    }
                    finish();
                }, e -> Ui.info(this, "Couldn't reopen", String.valueOf(e.getMessage()))));
            } else {
                f.button("Close account", false, v -> startClose(s));
            }
            f.dangerButton("Delete account", v -> confirmDelete());
        }
    }

    /**
     * Permanent deletion is only for accounts nothing refers to. Anything with history must be
     * closed instead, so other accounts' balances and transfers stay exactly as they were.
     */
    private void confirmDelete() {
        Context app = getApplicationContext();
        Bg.run(this, () -> Repository.of(app).txnCountForAccount(account.id), count -> {
            if (count > 0) {
                Ui.info(this, "Can't delete " + account.name, "It has " + count + (count == 1 ? " entry" : " entries")
                        + " (transfers to or from it included). Deleting it would change other accounts' balances and "
                        + "history. Close it instead: its balance moves to another account and its history stays searchable.");
                return;
            }
            Ui.confirm(this, "Delete " + account.name + "?", "This account has no entries. It will be removed permanently.",
                    "Delete", () -> Bg.run(this, () -> Repository.of(app).deleteAccount(account.id), result -> {
                        switch (result) {
                            case DELETED:
                            case MISSING:
                                finish();
                                break;
                            case HAS_SCHEDULES:
                                Ui.info(this, "Can't delete " + account.name, "Scheduled payments use this account. Delete those "
                                        + "schedules first, or close the account (which ends them).");
                                break;
                            default:
                                Ui.info(this, "Can't delete " + account.name, "It has entries now. Close it instead.");
                        }
                    }));
        });
    }

    /** Close: settle any balance to another account, end its schedules, then mark it closed. */
    private void startClose(Snapshot s) {
        Context app = getApplicationContext();
        Bg.run(this, () -> Repository.of(app).closurePlan(account.id), plan -> {
            if (plan.account == null) {
                finish();
                return;
            }
            if (plan.planned > 0) {
                Ui.info(this, "Can't close yet", plan.planned + (plan.planned == 1 ? " entry is" : " entries are")
                        + " dated after today on this account. Delete them or move them to another account first.");
                return;
            }
            if (plan.heldUnattributed != 0) {
                Ui.info(this, "Can't close yet", "Part of the others'-money balance here isn't linked to a person. Correct it first.");
                return;
            }
            StringBuilder msg = new StringBuilder();
            if (plan.needsSettlement()) {
                msg.append("Its balance today moves to the account you pick next, as ordinary transfers dated today:");
                String[] names = {"Monthly", "Savings", "Invest reserve"};
                for (int i = 0; i < 3; i++) {
                    if (plan.funds[i] != 0) msg.append("\n• ").append(names[i]).append(": ").append(Money.format(plan.funds[i]));
                }
                for (java.util.Map.Entry<Long, Long> e : plan.heldByPerson.entrySet()) {
                    msg.append("\n• ").append(plan.personNames.get(e.getKey())).append("'s money: ").append(Money.format(e.getValue()));
                }
            } else {
                msg.append("Its balance is zero.");
            }
            if (!plan.rules.isEmpty()) {
                msg.append("\n\nThese schedules use it and will end today:");
                for (com.kshitij.accounttracker.data.entity.RecurringRule r : plan.rules) msg.append("\n• ").append(r.name);
            }
            msg.append("\n\nIts history stays (and stays searchable). You can reopen it later.");
            boolean needsDest = plan.needsSettlement();
            Ui.confirm(this, "Close " + account.name + "?", msg.toString(), needsDest ? "Choose account" : "Close", () -> {
                if (!needsDest) {
                    doClose(null);
                    return;
                }
                Pickers.account(this, s, "Move the balance to", account.id, a -> doClose(a.id));
            });
        }, e -> Ui.info(this, "Couldn't check the account", String.valueOf(e.getMessage())));
    }

    private void doClose(Long destId) {
        save(() -> {
            Repository.of(getApplicationContext()).closeAccount(account.id, destId);
            return null;
        }, true, e -> Ui.info(this, "Couldn't close the account", String.valueOf(e.getMessage())));
    }
}
