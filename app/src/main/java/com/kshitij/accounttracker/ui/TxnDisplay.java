package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.Intent;
import android.widget.LinearLayout;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;

/** How a ledger entry looks in a list. */
public final class TxnDisplay {
    private TxnDisplay() {}

    public static Cards.Row add(LinearLayout parent, Txn t, Snapshot s, boolean showDate) {
        Context c = parent.getContext();
        Cards.Row r = Cards.inflateRow(c, parent);
        String emoji;
        int color;
        String title;
        String amount;
        int amountColor;
        StringBuilder sub = new StringBuilder();

        switch (t.type) {
            case EXPENSE:
            case INCOME: {
                Category cat = s.category(t.categoryId);
                Category top = s.topCategory(t.categoryId);
                emoji = cat != null ? cat.emoji : (t.type == com.kshitij.accounttracker.domain.TxType.INCOME ? "💵" : "🧾");
                color = top != null ? Palette.orDefault(top.color, top.id) : Palette.SLATE;
                title = cat != null ? s.categoryLabel(t.categoryId) : t.type.label;
                boolean income = t.type == com.kshitij.accounttracker.domain.TxType.INCOME;
                amount = (income ? "+" : "-") + Money.format(t.amount);
                amountColor = Ui.color(c, income ? R.color.income : R.color.expense);
                sub.append(s.accountName(t.accountId));
                if (t.fund != Fund.MONTHLY) sub.append(income ? " → " : " · from ").append(t.fund.label);
                break;
            }
            case TRANSFER: {
                emoji = "⇄";
                color = Palette.SLATE;
                boolean sameAccount = t.toAccountId != null && t.toAccountId == t.accountId;
                Fund to = t.toFund != null ? t.toFund : Fund.MONTHLY;
                if (sameAccount) {
                    title = t.fund.label + " → " + to.label;
                    sub.append(s.accountName(t.accountId));
                } else {
                    title = "Transfer to " + s.accountName(t.toAccountId);
                    sub.append(s.accountName(t.accountId)).append(" (").append(t.fund.label).append(") → ")
                            .append(s.accountName(t.toAccountId)).append(" (").append(to.label).append(")");
                }
                if (t.system) emoji = "↻";
                amount = Money.format(t.amount);
                amountColor = Ui.color(c, to == Fund.SAVINGS ? R.color.savings : R.color.text_primary);
                break;
            }
            case INVEST:
            case REDEEM: {
                Holding h = t.holdingId == null ? null : s.holdingById.get(t.holdingId);
                emoji = h != null ? h.type.emoji : "📈";
                color = Palette.PURPLE;
                boolean in = t.type == com.kshitij.accounttracker.domain.TxType.INVEST;
                title = (in ? "Invested in " : "Withdrawn from ") + (h != null ? h.name : "investment");
                amount = (in ? "-" : "+") + Money.format(t.amount);
                amountColor = Ui.color(c, in ? R.color.invest : R.color.income);
                sub.append(s.accountName(t.accountId));
                if (t.fund != Fund.MONTHLY) sub.append(in ? " · from " : " → ").append(t.fund.label);
                break;
            }
            case LEND:
            case LEND_RETURN: {
                boolean out = t.type == com.kshitij.accounttracker.domain.TxType.LEND;
                emoji = out ? "🤝" : "💸";
                color = out ? Palette.ORANGE : Palette.GREEN;
                title = (out ? "Lent to " : "Repaid by ") + s.personName(t.personId);
                amount = (out ? "-" : "+") + Money.format(t.amount);
                amountColor = Ui.color(c, out ? R.color.warning : R.color.income);
                sub.append(s.accountName(t.accountId));
                if (t.fund != Fund.MONTHLY) sub.append(out ? " · from " : " → ").append(t.fund.label);
                com.kshitij.accounttracker.data.entity.Loan l = t.loanId == null ? null : s.loanById.get(t.loanId);
                if (l != null && !l.title.isEmpty()) sub.append(" · ").append(l.title);
                break;
            }
            case HOLD_IN:
            case HOLD_OUT:
            case HOLD_MARK:
            case HOLD_RELEASE: {
                emoji = "👥";
                color = Palette.TEAL;
                String who = s.personName(t.personId);
                switch (t.type) {
                    case HOLD_IN:
                        title = "Received for " + who;
                        amount = "+" + Money.format(t.amount);
                        break;
                    case HOLD_OUT:
                        title = "Paid out for " + who;
                        amount = "-" + Money.format(t.amount);
                        break;
                    case HOLD_MARK:
                        title = t.fund.label + " → " + who + "'s money";
                        amount = Money.format(t.amount);
                        break;
                    default:
                        title = who + "'s money → " + t.fund.label;
                        amount = Money.format(t.amount);
                        break;
                }
                amountColor = Ui.color(c, R.color.text_secondary);
                sub.append(s.accountName(t.accountId)).append(" · others' money");
                break;
            }
            default: {
                emoji = "⚖️";
                color = Palette.SLATE;
                title = t.note != null && !t.note.isEmpty() ? t.note : "Balance adjustment";
                amount = Money.signed(t.amount);
                amountColor = Ui.signColor(c, t.amount);
                sub.append(s.accountName(t.accountId)).append(" · ").append(t.fund.label);
                break;
            }
        }
        if (t.recurringId != null) sub.append(" · scheduled");
        if (t.has(Txn.FLAG_UNVERIFIED)) sub.append(" · unverified");
        if ((t.flags & Txn.REVIEW_FLAGS) != 0) sub.append(" · to review");
        if (t.date.isAfter(s.today)) sub.append(" · planned");
        if (t.isRollover()) sub.append(" · end-of-cycle move");
        if (t.note != null && !t.note.isEmpty() && t.type != com.kshitij.accounttracker.domain.TxType.ADJUST
                && (t.recurringId == null)) {
            sub.append(" · ").append(t.note);
        }
        if (showDate) sub.insert(0, Ui.shortDate(t.date) + " · ");

        Ui.icon(r.icon, emoji, color, false);
        r.title.setText(title);
        r.sub(sub.toString());
        r.amount.setText(amount);
        r.amount.setTextColor(amountColor);
        r.root.setOnClickListener(v -> {
            Intent i = new Intent(c, EditTransactionActivity.class);
            i.putExtra(EditTransactionActivity.EXTRA_ID, t.id);
            c.startActivity(i);
        });
        parent.addView(r.root);
        return r;
    }
}
