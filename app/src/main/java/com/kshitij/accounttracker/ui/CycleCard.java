package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.CycleStats;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.ui.widget.DonutChartView;

/** The salary-cycle card: how this cycle's money was spent, invested, saved and what's left. */
public final class CycleCard {
    private CycleCard() {}

    public static CycleStats add(LinearLayout parent, Snapshot s, Cycle cycle, View.OnClickListener open) {
        Context c = parent.getContext();
        CycleStats st = s.stats(cycle);
        boolean current = cycle.contains(s.today);
        String sub = cycle.label();
        if (current) sub += " · " + cycle.daysLeft(s.today) + " days left";
        else if (cycle.start.isAfter(s.today)) sub += " · upcoming";
        Cards.Card card = Cards.add(parent, current ? "This salary cycle" : "Salary cycle", sub, open);

        long available = st.available();
        long left = st.left();

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        DonutChartView donut = new DonutChartView(c);
        long[] vals = {st.spent, st.invested, st.saved, st.lent, Math.max(0, left)};
        int[] cols = {Palette.SPENT, Palette.INVESTED, Palette.SAVED, Palette.ORANGE, Palette.LEFT};
        String used = available > 0 ? Ui.pct(100.0 * (available - Math.max(0, left)) / available) : "—";
        donut.setData(vals, cols, used, "used");
        top.addView(donut, new LinearLayout.LayoutParams(Ui.dp(c, 124), Ui.dp(c, 124)));

        LinearLayout right = new LinearLayout(c);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(Ui.dp(c, 16), 0, 0, 0);
        right.addView(Ui.text(c, left >= 0 ? "Left to spend" : "Overspent by", 13, R.color.text_secondary));
        TextView big = Ui.text(c, Money.format(Math.abs(left)), 26, R.color.text_primary);
        big.setTextColor(Ui.color(c, left >= 0 ? R.color.monthly : R.color.expense));
        right.addView(big);
        if (current && left > 0) {
            right.addView(Ui.text(c, Money.format(st.perDayLeft(s.today)) + " per day", 13.5f, R.color.text_secondary));
        }
        right.addView(Ui.text(c, "of " + Money.format(available) + " available", 13, R.color.text_secondary));
        top.addView(right, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.body.addView(top);

        LinearLayout legend = new LinearLayout(c);
        legend.setOrientation(LinearLayout.VERTICAL);
        legend.setPadding(0, Ui.dp(c, 10), 0, 0);
        card.body.addView(legend);
        Cards.legend(legend, Palette.SPENT, "Spent", line(st.spent, available), 0);
        Cards.legend(legend, Palette.INVESTED, "Invested", line(st.invested, available), 0);
        Cards.legend(legend, Palette.SAVED, "Saved", line(st.saved, available), 0);
        if (st.lent > 0) Cards.legend(legend, Palette.ORANGE, "Lent to people", line(st.lent, available), 0);
        Cards.legend(legend, Palette.LEFT, "Left", line(Math.max(0, left), available), 0);
        legend.addView(Ui.divider(c));
        StringBuilder from = new StringBuilder();
        from.append("Carried over ").append(Money.format(st.carriedOver))
                .append(" + income ").append(Money.format(st.income));
        if (st.salary > 0 && st.salary != st.income) from.append(" (salary ").append(Money.format(st.salary)).append(")");
        if (st.movedIn > 0) from.append(" + moved in ").append(Money.format(st.movedIn));
        if (st.otherIn > 0) from.append(" + withdrawals ").append(Money.format(st.otherIn));
        if (st.loanReturns > 0) from.append(" + loan repayments ").append(Money.format(st.loanReturns));
        if (st.adjustments != 0) from.append(" + adjustments ").append(Money.signed(st.adjustments));
        Cards.note(legend, from.toString());

        if (st.plannedCount > 0) {
            Cards.note(legend, st.plannedCount + " planned " + (st.plannedCount == 1 ? "entry" : "entries")
                    + " later in this cycle (" + Money.signed(st.plannedMonthly) + " on Monthly) aren't counted until their date.");
        }
        if (current && st.salary == 0 && st.income == 0) {
            Cards.note(legend, "No salary recorded in this cycle yet. Tap + → Income → Salary when it arrives.");
        }
        if (st.spentFromSavings > 0) {
            Cards.warning(legend, "⚠ " + Money.format(st.spentFromSavings) + " was paid from Savings (not counted against salary).");
        }
        if (st.spentFromReserve > 0) {
            Cards.warning(legend, "⚠ " + Money.format(st.spentFromReserve) + " was spent from the Invest reserve.");
        }
        if (left < 0) {
            Cards.warning(legend, "⚠ You've spent " + Money.format(-left) + " more than this cycle's money.");
        }
        return st;
    }

    private static String line(long v, long available) {
        String amt = Money.format(v);
        if (available <= 0 || Money.masked()) return amt;
        return amt + "  ·  " + Ui.pct(100.0 * v / available);
    }
}
