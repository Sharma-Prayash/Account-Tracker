package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.Intent;
import android.widget.LinearLayout;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.domain.CycleStats;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.HoldingType;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.Recurrence;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.ui.widget.DonutChartView;

import java.util.EnumMap;
import java.util.Map;

public class InvestFragment extends TabFragment {

    @Override
    public String title() {
        return "Investments";
    }

    @Override
    public void onFab() {
        startActivity(new Intent(getActivity(), EditHoldingActivity.class));
    }

    @Override
    protected void render(Snapshot s) {
        Context c = requireContext();
        long value = 0, invested = 0, redeemed = 0, monthlySip = 0;
        int unknown = 0;
        Map<HoldingType, Long> byType = new EnumMap<>(HoldingType.class);
        for (Holding h : s.holdings) {
            if (h.closed) continue;
            Snapshot.HoldingStats hs = s.holdingStats(h);
            if (hs.unknown) {
                // Its value can't be estimated (R10): left out of every total, and said so below.
                unknown++;
                continue;
            }
            value += hs.value;
            invested += hs.invested;
            redeemed += hs.redeemed;
            Long cur = byType.get(h.type);
            byType.put(h.type, (cur == null ? 0 : cur) + hs.value);
        }
        for (RecurringRule r : s.rules) {
            if (r.active && r.kind == TxType.INVEST) monthlySip += Recurrence.monthlyEquivalent(r.amount, r.freq);
        }
        long gain = value + redeemed - invested;

        Cards.Card sum = Cards.add(content, "Portfolio", "Current value", null);
        Cards.big(sum.body, Money.format(value), 0);
        if (unknown > 0) {
            Cards.warning(sum.body, "⚠ Incomplete: " + unknown + (unknown == 1 ? " investment is" : " investments are")
                    + " left out of these totals because " + (unknown == 1 ? "its" : "their")
                    + " value is unknown (after a withdrawal). Open it and enter what's left.");
        }
        Cards.legend(sum.body, 0, "Invested", Money.format(invested), 0);
        if (redeemed > 0) Cards.legend(sum.body, 0, "Withdrawn", Money.format(redeemed), 0);
        Cards.legend(sum.body, 0, "Gain / loss", Money.signed(gain)
                + (invested > 0 ? "  (" + Ui.pct(gain * 100.0 / invested) + ")" : ""), Ui.signColor(c, gain));
        sum.body.addView(Ui.divider(c));
        Cards.legend(sum.body, 0, "Monthly SIP / RD commitments", Money.format(monthlySip), 0);
        Cards.legend(sum.body, 0, "Cash in Invest reserve", Money.format(s.ledger.fundTotal(Fund.INVEST)), 0);
        CycleStats st = s.stats(s.currentCycle());
        Cards.legend(sum.body, 0, "Invested from salary this cycle", Money.format(st.invested), 0);

        if (byType.size() > 1 && value > 0) {
            Cards.Card alloc = Cards.add(content, "Allocation", null, null);
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            DonutChartView donut = new DonutChartView(c);
            long[] vals = new long[byType.size()];
            int[] cols = new int[byType.size()];
            int i = 0;
            LinearLayout legend = new LinearLayout(c);
            legend.setOrientation(LinearLayout.VERTICAL);
            legend.setPadding(Ui.dp(c, 14), 0, 0, 0);
            for (Map.Entry<HoldingType, Long> e : byType.entrySet()) {
                vals[i] = e.getValue();
                cols[i] = Palette.forIndex(e.getKey().ordinal() + 1);
                Cards.legend(legend, cols[i], e.getKey().label, Ui.pct(e.getValue() * 100.0 / value), 0);
                i++;
            }
            donut.setData(vals, cols, Money.compact(value), "value");
            row.addView(donut, new LinearLayout.LayoutParams(Ui.dp(c, 120), Ui.dp(c, 120)));
            row.addView(legend, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            alloc.body.addView(row);
        }

        Cards.Card list = Cards.add(content, "Holdings", null, null);
        boolean any = false, anyClosed = false;
        for (Holding h : s.holdings) {
            if (h.closed) {
                anyClosed = true;
                continue;
            }
            any = true;
            holdingRow(list.body, s, h);
        }
        if (!any) {
            Cards.note(list.body, "Add your mutual funds / SIPs, RDs, FDs, stocks, PPF… with + . Then set up the monthly "
                    + "SIP or RD instalment so it's deducted automatically from the right account and fund.");
        }
        if (anyClosed) {
            Cards.Card closed = Cards.add(content, "Closed", null, null);
            for (Holding h : s.holdings) if (h.closed) holdingRow(closed.body, s, h);
        }
    }

    private void holdingRow(LinearLayout parent, Snapshot s, Holding h) {
        Context c = parent.getContext();
        Snapshot.HoldingStats hs = s.holdingStats(h);
        StringBuilder sub = new StringBuilder(h.type.label);
        if (h.institution != null && !h.institution.isEmpty()) sub.append(" · ").append(h.institution);
        RecurringRule r = s.activeRuleFor(h.id);
        if (r != null) sub.append(" · ").append(Money.format(r.amount)).append(" ").append(r.freq.label.toLowerCase());
        Cards.Row row = Cards.row(parent, h.type.emoji, Palette.orDefault(h.color, h.type.ordinal() + 1), h.name, sub.toString(),
                hs.unknown ? "Value unknown" : Money.format(hs.value), 0, v -> {
                    Intent i = new Intent(c, HoldingDetailActivity.class);
                    i.putExtra(HoldingDetailActivity.EXTRA_ID, h.id);
                    startActivity(i);
                });
        if (hs.unknown) {
            row.second("⚠ Enter what's left", Ui.color(c, R.color.expense));
            if (h.closed) row.root.setAlpha(0.6f);
            return;
        }
        long g = hs.gain();
        row.second(hs.invested > 0 ? Money.signed(g) + " (" + Ui.pct(hs.gainPct()) + ")" : null, Ui.signColor(c, g));
        if (h.closed) row.root.setAlpha(0.6f);
        if (g == 0) row.amount2.setTextColor(Ui.color(c, R.color.text_secondary));
    }
}
