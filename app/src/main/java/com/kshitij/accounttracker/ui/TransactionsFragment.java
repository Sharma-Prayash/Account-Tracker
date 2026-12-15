package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** All entries, browsed one salary cycle at a time (or all time), with filters and search. */
public class TransactionsFragment extends TabFragment {
    private static final int MAX_ROWS = 500;

    private Cycle shown;
    private boolean allTime;
    private TxType type;
    private boolean investOnly;
    private boolean peopleOnly;
    private Long accountId;
    private String query = "";

    private LinearLayout list;
    private TextView periodLabel;
    private TextView accountChip;
    private boolean controlsBuilt;

    @Override
    public String title() {
        return "Transactions";
    }

    @Override
    protected boolean clearOnRender() {
        return false;
    }

    @Override
    protected void render(Snapshot s) {
        // Set the period first: building the chips fires their listener, which renders the list.
        if (shown == null) shown = s.currentCycle();
        else shown = s.calc.cycleFor(shown.start);
        if (!controlsBuilt) buildControls(requireContext());
        renderList(s);
    }

    private void buildControls(Context c) {
        controlsBuilt = true;
        Cards.Card card = Cards.add(content, null, null, null);
        LinearLayout nav = new LinearLayout(c);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        ImageView prev = arrow(c, R.drawable.ic_chevron_left, "Previous cycle");
        ImageView next = arrow(c, R.drawable.ic_chevron_right, "Next cycle");
        periodLabel = Ui.text(c, "", 16, R.color.text_primary);
        periodLabel.setGravity(Gravity.CENTER);
        prev.setOnClickListener(v -> {
            if (snap == null) return;
            allTime = false;
            shown = snap.calc.previous(shown);
            renderList(snap);
        });
        next.setOnClickListener(v -> {
            if (snap == null) return;
            allTime = false;
            shown = snap.calc.next(shown);
            renderList(snap);
        });
        periodLabel.setOnClickListener(v -> {
            if (snap == null) return;
            Ui.pick(c, "Show", new CharSequence[]{"Current cycle", "All time"}, w -> {
                allTime = w == 1;
                shown = snap.currentCycle();
                renderList(snap);
            });
        });
        nav.addView(prev);
        nav.addView(periodLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        nav.addView(next);
        card.body.addView(nav);

        ChipGroup chips = new ChipGroup(c);
        chips.setSingleSelection(true);
        chips.setSelectionRequired(true);
        String[] names = {"All", "Expenses", "Income", "Transfers", "Investments", "People"};
        for (int i = 0; i < names.length; i++) {
            Chip chip = new Chip(c, null, com.google.android.material.R.attr.chipStyle);
            chip.setText(names[i]);
            chip.setCheckable(true);
            chip.setId(android.view.View.generateViewId());
            final int idx = i;
            chip.setOnCheckedChangeListener((b, checked) -> {
                if (!checked) return;
                type = idx == 1 ? TxType.EXPENSE : idx == 2 ? TxType.INCOME : idx == 3 ? TxType.TRANSFER : null;
                investOnly = idx == 4;
                peopleOnly = idx == 5;
                if (snap != null) renderList(snap);
            });
            chips.addView(chip);
            if (i == 0) chip.setChecked(true);
        }
        card.body.addView(chips);

        accountChip = Ui.text(c, "All accounts ▾", 14, R.color.primary);
        accountChip.setPadding(Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 2));
        accountChip.setOnClickListener(v -> pickAccount(c));
        card.body.addView(accountChip);

        Form f = new Form(c, card.body);
        Form.Field search = f.text("Search notes, categories, accounts", InputType.TYPE_CLASS_TEXT);
        search.edit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int d) {}

            @Override
            public void afterTextChanged(Editable e) {
                query = e.toString().trim().toLowerCase(Locale.ROOT);
                if (snap != null) renderList(snap);
            }
        });

        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list);
    }

    private ImageView arrow(Context c, int res, String desc) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setContentDescription(desc);
        int p = Ui.dp(c, 10);
        iv.setPadding(p, p, p, p);
        android.util.TypedValue tv = new android.util.TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        iv.setBackgroundResource(tv.resourceId);
        return iv;
    }

    private void pickAccount(Context c) {
        if (snap == null) return;
        List<Account> accs = snap.accounts;
        CharSequence[] items = new CharSequence[accs.size() + 1];
        items[0] = "All accounts";
        for (int i = 0; i < accs.size(); i++) items[i + 1] = accs.get(i).name;
        Ui.pick(c, "Account", items, w -> {
            accountId = w == 0 ? null : accs.get(w - 1).id;
            accountChip.setText((w == 0 ? "All accounts" : accs.get(w - 1).name) + " ▾");
            renderList(snap);
        });
    }

    private boolean matches(Snapshot s, Txn t) {
        if (!allTime && !shown.contains(t.date)) return false;
        if (investOnly && t.type != TxType.INVEST && t.type != TxType.REDEEM) return false;
        if (type != null && t.type != type) return false;
        if (peopleOnly && t.personId == null) return false;
        if (accountId != null && t.accountId != accountId && (t.toAccountId == null || !t.toAccountId.equals(accountId))) return false;
        if (query.isEmpty()) return true;
        StringBuilder hay = new StringBuilder();
        if (t.note != null) hay.append(t.note).append(' ');
        String cat = s.categoryLabel(t.categoryId);
        if (cat != null) hay.append(cat).append(' ');
        hay.append(s.accountName(t.accountId)).append(' ');
        if (t.toAccountId != null) hay.append(s.accountName(t.toAccountId)).append(' ');
        Holding h = t.holdingId == null ? null : s.holdingById.get(t.holdingId);
        if (h != null) hay.append(h.name).append(' ');
        if (t.personId != null) hay.append(s.personName(t.personId)).append(' ');
        hay.append(Money.toInput(t.amount));
        return hay.toString().toLowerCase(Locale.ROOT).contains(query);
    }

    private void renderList(Snapshot s) {
        Context c = getContext();
        if (c == null || list == null) return;
        periodLabel.setText(allTime ? "All time" : shown.label());
        list.removeAllViews();
        List<Txn> rows = new ArrayList<>();
        long in = 0, out = 0;
        for (Txn t : s.txns) {
            if (!matches(s, t)) continue;
            rows.add(t);
            if (t.type == TxType.INCOME) in += t.amount;
            else if (t.type == TxType.EXPENSE) out += t.amount;
        }
        Cards.Card sum = Cards.add(list, null, null, null);
        Cards.legend(sum.body, Ui.color(c, R.color.income), "Income", Money.format(in), 0);
        Cards.legend(sum.body, Ui.color(c, R.color.expense), "Expenses", Money.format(out), 0);
        Cards.legend(sum.body, 0, rows.size() + (rows.size() == 1 ? " entry" : " entries"), "", 0);

        if (rows.isEmpty()) {
            Cards.Card e = Cards.add(list, null, null, null);
            Cards.empty(e.body, s.txns.isEmpty() ? "No transactions yet. Tap + to add your first one." : "Nothing matches these filters.");
            return;
        }
        Cards.Card card = null;
        LocalDate day = null;
        int n = 0;
        for (Txn t : rows) {
            if (n++ >= MAX_ROWS) {
                Cards.note(card.body, "Showing the latest " + MAX_ROWS + " entries. Narrow the filters to see more.");
                break;
            }
            if (!t.date.equals(day)) {
                day = t.date;
                card = Cards.add(list, Ui.dayLabel(day, s.today), null, null);
                card.title.setTextSize(15);
            }
            TxnDisplay.add(card.body, t, s, false);
        }
    }
}
