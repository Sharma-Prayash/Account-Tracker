package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.domain.BudgetProgress;
import com.kshitij.accounttracker.domain.CycleStats;
import com.kshitij.accounttracker.domain.Money;

public class BudgetsFragment extends TabFragment {

    @Override
    public String title() {
        return "Budgets";
    }

    @Override
    public void onFab() {
        startActivity(new Intent(getActivity(), EditBudgetActivity.class));
    }

    @Override
    protected void render(Snapshot s) {
        Context c = requireContext();
        CycleStats st = s.stats(s.currentCycle());
        long limits = 0, spent = 0;
        for (Budget b : s.budgets) {
            if (!Budget.PERIOD_CYCLE.equals(b.period)) continue;
            BudgetProgress p = s.progress(b);
            limits += b.limitAmount;
            spent += p.spent;
        }
        Cards.Card sum = Cards.add(content, "This cycle", s.currentCycle().label(), null);
        Cards.legend(sum.body, Palette.LEFT, "Salary money available", Money.format(st.available()), 0);
        Cards.legend(sum.body, Palette.SPENT, "Spent so far", Money.format(st.spent), 0);
        if (limits > 0) {
            Cards.legend(sum.body, Palette.ORANGE, "Budgeted (cycle budgets)", Money.format(limits), 0);
            Cards.legend(sum.body, Palette.SLATE, "Spent in budgeted categories", Money.format(spent), 0);
            if (st.available() > 0 && limits > st.available()) {
                Cards.warning(sum.body, "⚠ Your budgets add up to more than this cycle's money.");
            }
        }

        if (s.budgets.isEmpty()) {
            Cards.Card e = Cards.add(content, "No budgets yet", null, null);
            Cards.note(e.body, "Create a budget for a category (e.g. Food & Drinks ₹8,000 per cycle) or for a period "
                    + "like a trip. You'll see how much is left and how much you can spend per day. Tap + to add one.");
            return;
        }
        Cards.Card list = Cards.add(content, "Budgets", null, null);
        for (Budget b : s.budgets) {
            BudgetProgress p = s.progress(b);
            progressRow(list.body, s, b, p, v -> {
                Intent i = new Intent(c, EditBudgetActivity.class);
                i.putExtra(EditBudgetActivity.EXTRA_ID, b.id);
                startActivity(i);
            });
        }
    }

    static void progressRow(LinearLayout parent, Snapshot s, Budget b, BudgetProgress p, View.OnClickListener click) {
        Context c = parent.getContext();
        float f = p.fraction();
        int bar = f >= 1f ? Ui.color(c, R.color.expense) : f >= 0.8f ? Palette.ORANGE : Palette.GREEN;
        StringBuilder sub = new StringBuilder();
        boolean running = p.period.contains(s.today);
        if (p.left() >= 0) {
            sub.append(Money.format(p.left())).append(" left");
            if (running && p.daysLeft() > 0) {
                sub.append(" · ").append(Money.format(p.perDay())).append("/day · ").append(p.daysLeft()).append(" days left");
            }
        } else {
            sub.append("Over by ").append(Money.format(-p.left()));
        }
        if (running && p.forecast() > p.limit && p.left() >= 0) {
            sub.append("\nAt this pace: ").append(Money.format(p.forecast())).append(" by ").append(Ui.shortDate(p.period.end));
        }
        if (Budget.PERIOD_CUSTOM.equals(b.period)) {
            sub.append("\n").append(p.period.label());
        }
        String cats = categoryNames(s, b);
        if (cats != null) sub.append("\n").append(cats);
        String emoji = b.emoji;
        int color = Palette.orDefault(b.color, b.id);
        if (emoji == null) {
            Category first = b.categorySet().isEmpty() ? null : s.category(b.categorySet().iterator().next());
            emoji = first != null ? first.emoji : "🎯";
            if (b.color == 0 && first != null) color = Palette.orDefault(first.color, first.id);
        }
        Cards.progress(parent, emoji, color, b.name,
                Money.format(p.spent) + " / " + Money.format(p.limit), f, bar, sub.toString(), click);
    }

    static String categoryNames(Snapshot s, Budget b) {
        if (b.categorySet().isEmpty()) return "All expenses";
        StringBuilder sb = new StringBuilder();
        for (Long id : b.categorySet()) {
            Category k = s.category(id);
            if (k == null) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(k.name);
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}
