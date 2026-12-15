package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.CycleStats;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.ui.widget.BarChartView;
import com.kshitij.accounttracker.ui.widget.DonutChartView;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class AnalyticsFragment extends TabFragment {
    private static final DateTimeFormatter MON = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH);
    private Cycle shown;

    @Override
    public String title() {
        return "Analytics";
    }

    @Override
    public boolean hasFab() {
        return false;
    }

    @Override
    protected void render(Snapshot s) {
        Context c = requireContext();
        if (shown == null) shown = s.currentCycle();
        else shown = s.calc.cycleFor(shown.start); // settings may have changed
        navigator(s, c);
        CycleStats st = CycleCard.add(content, s, shown, null);
        comparison(s, c, st);
        categories(s, c);
        history(s, c);
        biggest(s, c);
    }

    private void navigator(Snapshot s, Context c) {
        Cards.Card card = Cards.add(content, null, null, null);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView prev = arrow(c, R.drawable.ic_chevron_left, "Previous cycle");
        ImageView next = arrow(c, R.drawable.ic_chevron_right, "Next cycle");
        TextView label = Ui.text(c, shown.label(), 16, R.color.text_primary);
        label.setGravity(Gravity.CENTER);
        label.setOnClickListener(v -> {
            shown = s.currentCycle();
            refresh();
        });
        prev.setOnClickListener(v -> {
            shown = s.calc.previous(shown);
            refresh();
        });
        next.setOnClickListener(v -> {
            shown = s.calc.next(shown);
            refresh();
        });
        row.addView(prev);
        row.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(next);
        card.body.addView(row);
        if (!shown.contains(s.today)) Cards.note(card.body, "Tap the dates to jump back to the current cycle.").setGravity(Gravity.CENTER);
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

    private void comparison(Snapshot s, Context c, CycleStats st) {
        CycleStats prev = s.stats(s.calc.previous(shown));
        Cards.Card card = Cards.add(content, "Compared with the previous cycle", null, null);
        Cards.legend(card.body, 0, "Income", change(st.income, prev.income), 0);
        Cards.legend(card.body, 0, "Spent", change(st.spent, prev.spent), 0);
        Cards.legend(card.body, 0, "Invested", change(st.invested, prev.invested), 0);
        Cards.legend(card.body, 0, "Saved", change(st.saved, prev.saved), 0);
        long in = st.income + st.carriedOver;
        if (st.income > 0) {
            double rate = 100.0 * (st.invested + st.saved) / st.income;
            Cards.note(card.body, "Savings rate (saved + invested ÷ income): " + Ui.pct(rate));
        } else if (in > 0) {
            Cards.note(card.body, "No income recorded in this cycle.");
        }
    }

    private static String change(long now, long before) {
        String s = Money.format(now);
        if (before <= 0) return s;
        double pct = 100.0 * (now - before) / before;
        return s + "  (" + (pct >= 0 ? "+" : "") + Ui.pct(pct) + ")";
    }

    private void categories(Snapshot s, Context c) {
        Map<Category, Long> br = s.expenseBreakdown(shown);
        Cards.Card card = Cards.add(content, "Expenses by category", "All funds", null);
        if (br.isEmpty()) {
            Cards.note(card.body, "No expenses in this cycle.");
            return;
        }
        long total = 0;
        for (long v : br.values()) total += v;
        DonutChartView donut = new DonutChartView(c);
        long[] vals = new long[br.size()];
        int[] cols = new int[br.size()];
        int i = 0;
        for (Map.Entry<Category, Long> e : br.entrySet()) {
            vals[i] = e.getValue();
            cols[i] = Palette.orDefault(e.getKey().color, e.getKey().id);
            i++;
        }
        donut.setData(vals, cols, Money.compact(total), "Expenses");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(c, 160), Ui.dp(c, 160));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = Ui.dp(c, 8);
        card.body.addView(donut, lp);
        for (Map.Entry<Category, Long> e : br.entrySet()) {
            Category k = e.getKey();
            Cards.progress(card.body, k.emoji, Palette.orDefault(k.color, k.id), k.name,
                    Money.format(e.getValue()), (float) e.getValue() / total, Palette.orDefault(k.color, k.id),
                    Ui.pct(100.0 * e.getValue() / total) + " of expenses", null);
        }
    }

    private void history(Snapshot s, Context c) {
        int n = 6;
        String[] labels = new String[n];
        long[] income = new long[n];
        long[] spent = new long[n];
        Cycle cy = shown;
        for (int i = n - 1; i >= 0; i--) {
            CycleStats st = s.stats(cy);
            labels[i] = cy.start.format(MON);
            income[i] = st.income;
            spent[i] = st.spent + st.spentFromSavings + st.spentFromReserve;
            cy = s.calc.previous(cy);
        }
        Cards.Card card = Cards.add(content, "Last 6 cycles", "Income vs spent", null);
        BarChartView chart = new BarChartView(c);
        chart.setData(labels, income, spent, Ui.color(c, R.color.income), Ui.color(c, R.color.expense));
        card.body.addView(chart, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 170)));
        LinearLayout legend = new LinearLayout(c);
        legend.setOrientation(LinearLayout.HORIZONTAL);
        legend.setPadding(0, Ui.dp(c, 8), 0, 0);
        LinearLayout a = new LinearLayout(c);
        a.setOrientation(LinearLayout.VERTICAL);
        Cards.legend(a, Ui.color(c, R.color.income), "Income", "", 0);
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        Cards.legend(b, Ui.color(c, R.color.expense), "Spent", "", 0);
        legend.addView(a, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        legend.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.body.addView(legend);
    }

    private void biggest(Snapshot s, Context c) {
        List<Txn> list = new ArrayList<>();
        for (Txn t : s.effective) if (t.type == TxType.EXPENSE && shown.contains(t.date)) list.add(t);
        if (list.isEmpty()) return;
        list.sort((x, y) -> Long.compare(y.amount, x.amount));
        Cards.Card card = Cards.add(content, "Biggest expenses", null, null);
        for (int i = 0; i < Math.min(5, list.size()); i++) TxnDisplay.add(card.body, list.get(i), s, true);
    }
}
