package com.kshitij.accounttracker.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.TxnQuery;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.List;

/**
 * All entries, browsed one salary cycle at a time (or all time), with filters and search.
 * Filtering, totals and paging run in the database ({@link TxnQuery}); only one page of rows is
 * loaded at a time, and a newer search makes any older, slower one's result be ignored.
 */
public class TransactionsFragment extends TabFragment {
    private static final long SEARCH_DELAY_MS = 250;

    private Cycle shown;
    private boolean allTime;
    private TxType type;
    private boolean investOnly;
    private boolean peopleOnly;
    private boolean plannedOnly;
    private boolean unverifiedOnly;
    private Long accountId;
    private String query = "";

    private LinearLayout list;
    private TextView periodLabel;
    private TextView accountChip;
    private boolean controlsBuilt;

    /** Bumped on every new search: results of older searches are dropped. */
    private int generation;
    private TxnQuery current;
    private LocalDate lastDate;
    private Long lastId;
    private LocalDate groupDay;
    private Cards.Card groupCard;
    private MaterialButton moreButton;
    private boolean loading;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable searchLater = this::reloadList;

    @Override
    public String title() {
        return "Transactions";
    }

    @Override
    protected boolean clearOnRender() {
        return false;
    }

    /** Lookups only: the entries themselves are paged from the database. */
    @Override
    public void refresh() {
        Activity a = getActivity();
        if (a == null || content == null) return;
        Context app = a.getApplicationContext();
        Bg.run(a, () -> Snapshot.loadLookups(app), s -> {
            if (!isAdded() || content == null) return;
            snap = s;
            render(s);
        });
    }

    @Override
    protected void render(Snapshot s) {
        // Set the period first: building the chips fires their listener, which reloads the list.
        if (shown == null) shown = s.currentCycle();
        else shown = s.calc.cycleFor(shown.start);
        if (!controlsBuilt) buildControls(requireContext());
        reloadList();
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
            reloadList();
        });
        next.setOnClickListener(v -> {
            if (snap == null) return;
            allTime = false;
            shown = snap.calc.next(shown);
            reloadList();
        });
        periodLabel.setOnClickListener(v -> {
            if (snap == null) return;
            Ui.pick(c, "Show", new CharSequence[]{"Current cycle", "All time"}, w -> {
                allTime = w == 1;
                shown = snap.currentCycle();
                reloadList();
            });
        });
        nav.addView(prev);
        nav.addView(periodLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        nav.addView(next);
        card.body.addView(nav);

        ChipGroup chips = new ChipGroup(c);
        chips.setSingleSelection(true);
        chips.setSelectionRequired(true);
        String[] names = {"All", "Expenses", "Income", "Transfers", "Investments", "People", "Planned", "To check"};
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
                plannedOnly = idx == 6;
                unverifiedOnly = idx == 7;
                if (snap != null) reloadList();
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
        Form.Field search = f.text("Search notes, categories, accounts, amount", InputType.TYPE_CLASS_TEXT);
        search.edit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int d) {}

            @Override
            public void afterTextChanged(Editable e) {
                query = e.toString().trim();
                main.removeCallbacks(searchLater);
                main.postDelayed(searchLater, SEARCH_DELAY_MS);
            }
        });

        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list);
    }

    @Override
    public void onDestroyView() {
        main.removeCallbacks(searchLater);
        super.onDestroyView();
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
        for (int i = 0; i < accs.size(); i++) items[i + 1] = accs.get(i).name + (accs.get(i).isClosed() ? " (closed)" : "");
        Ui.pick(c, "Account", items, w -> {
            accountId = w == 0 ? null : accs.get(w - 1).id;
            accountChip.setText((w == 0 ? "All accounts" : accs.get(w - 1).name) + " ▾");
            reloadList();
        });
    }

    private TxnQuery buildQuery(Snapshot s) {
        TxnQuery q = new TxnQuery();
        if (!allTime && !plannedOnly && shown != null) {
            q.from = shown.start;
            q.to = shown.end;
        }
        q.type = type;
        q.investOnly = investOnly;
        q.peopleOnly = peopleOnly;
        q.unverifiedOnly = unverifiedOnly;
        if (plannedOnly) q.plannedAfter = s.today;
        q.accountId = accountId;
        q.setText(query, s);
        return q;
    }

    /** Starts a new search from the first page. */
    private void reloadList() {
        Activity a = getActivity();
        if (a == null || list == null || snap == null) return;
        Snapshot s = snap;
        int gen = ++generation;
        current = buildQuery(s);
        TxnQuery q = current;
        lastDate = null;
        lastId = null;
        groupDay = null;
        groupCard = null;
        moreButton = null;
        loading = true;
        periodLabel.setText(plannedOnly ? "Planned (after today)" : allTime ? "All time" : shown.label());
        Context app = a.getApplicationContext();
        Bg.run(a, () -> new Object[]{q.totals(app), q.page(app, null, null, TxnQuery.PAGE), TxnQuery.countAll(app)}, r -> {
            if (gen != generation || !isAdded() || list == null) return; // an obsolete search
            loading = false;
            TxnQuery.Totals totals = (TxnQuery.Totals) r[0];
            @SuppressWarnings("unchecked")
            List<Txn> rows = (List<Txn>) r[1];
            int all = (Integer) r[2];
            list.removeAllViews();
            Context c = requireContext();
            Cards.Card sum = Cards.add(list, null, null, null);
            Cards.legend(sum.body, Ui.color(c, R.color.income), "Income", Money.format(totals.income), 0);
            Cards.legend(sum.body, Ui.color(c, R.color.expense), "Expenses", Money.format(totals.expense), 0);
            Cards.legend(sum.body, 0, totals.count + (totals.count == 1 ? " entry" : " entries"), "", 0);
            if (rows.isEmpty()) {
                Cards.Card e = Cards.add(list, null, null, null);
                Cards.empty(e.body, all == 0 ? "No transactions yet. Tap + to add your first one." : "Nothing matches these filters.");
                return;
            }
            append(s, rows, totals.count);
        }, e -> {
            if (gen != generation || !isAdded()) return;
            loading = false;
            Ui.toast(requireContext(), "Couldn't load entries: " + e.getMessage());
        });
    }

    private void loadMore() {
        Activity a = getActivity();
        if (a == null || loading || current == null || snap == null) return;
        Snapshot s = snap;
        int gen = generation;
        TxnQuery q = current;
        LocalDate d = lastDate;
        Long id = lastId;
        loading = true;
        Context app = a.getApplicationContext();
        Bg.run(a, () -> q.page(app, d, id, TxnQuery.PAGE), rows -> {
            if (gen != generation || !isAdded()) return;
            loading = false;
            append(s, rows, -1);
        }, e -> {
            if (gen != generation || !isAdded()) return;
            loading = false;
            Ui.toast(requireContext(), "Couldn't load more: " + e.getMessage());
        });
    }

    /** Adds a page of rows, continuing the day grouping of the previous page. */
    private void append(Snapshot s, List<Txn> rows, int total) {
        if (moreButton != null) {
            list.removeView(moreButton);
            moreButton = null;
        }
        for (Txn t : rows) {
            if (groupCard == null || !t.date.equals(groupDay)) {
                groupDay = t.date;
                String title = Ui.dayLabel(groupDay, s.today) + (groupDay.isAfter(s.today) ? " · planned" : "");
                groupCard = Cards.add(list, title, null, null);
                groupCard.title.setTextSize(15);
            }
            TxnDisplay.add(groupCard.body, t, s, false);
            lastDate = t.date;
            lastId = t.id;
        }
        if (rows.size() == TxnQuery.PAGE) {
            moreButton = new MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            moreButton.setText("Show more");
            moreButton.setOnClickListener(v -> loadMore());
            list.addView(moreButton);
        }
    }
}
