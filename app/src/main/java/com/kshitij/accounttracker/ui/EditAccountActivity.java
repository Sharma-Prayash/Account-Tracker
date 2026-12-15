package com.kshitij.accounttracker.ui;

import android.text.InputType;

import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.domain.AccountType;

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
            f.dangerButton("Delete account", v -> Bg.run(this,
                    () -> Repository.of(getApplicationContext()).txnCountForAccount(account.id), count ->
                            Ui.confirm(this, "Delete " + account.name + "?",
                                    count == 0 ? "This account has no entries."
                                            : "This also deletes its " + count + " entries (including transfers to or from it) "
                                            + "and its scheduled payments. This can't be undone. Archive it instead to keep history.",
                                    "Delete", () -> Bg.run(this,
                                            () -> Repository.of(getApplicationContext()).deleteAccount(account.id), deleted -> {
                                                if (deleted) {
                                                    finish();
                                                } else {
                                                    Ui.info(this, "Can't delete this account",
                                                            "It has loan or others'-money entries. Deleting them would change what "
                                                                    + "people owe you or what you hold for them. Settle or delete those "
                                                                    + "entries first, or archive the account instead.");
                                                }
                                            }))));
        }
    }

    @Override
    public void finish() {
        super.finish();
    }
}
