package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.AutoBackup;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.domain.BudgetProgress;
import com.kshitij.accounttracker.domain.Cycle;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.ui.widget.DonutChartView;
import com.kshitij.accounttracker.ui.widget.LineChartView;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class DashboardFragment extends TabFragment {

    @Override
    public String title() {
        return "Dashboard";
    }

    @Override
    protected void render(Snapshot s) {
        Context c = requireContext();
        Cycle cycle = s.currentCycle();

        if (s.activeAccounts().isEmpty()) {
            Cards.Card welcome = Cards.add(content, "Start by adding an account", null, null);
            Cards.note(welcome.body, "Add each bank account, credit card, cash or UPI wallet you use. For each one you can say how "
                    + "much of its balance is savings, how much is this month's money, and how much is kept for investing.");
            MaterialButton b = new MaterialButton(c);
            b.setText("Add account");
            b.setOnClickListener(v -> startActivity(new Intent(c, EditAccountActivity.class)));
            welcome.body.addView(b);
        }

        reviews(s, c);
        CycleCard.add(content, s, cycle, v -> main().selectTab(R.id.nav_analytics));
        accounts(s, c);
        totalBalance(s, c, cycle);
        people(s, c);
        scheduled(s, c);
        budgets(s, c);
        categories(s, c, cycle);
    }

    private void accounts(Snapshot s, Context c) {
        List<Account> list = s.activeAccounts();
        if (list.isEmpty()) return;
        Cards.Card card = Cards.add(content, "Accounts", null, v -> startActivity(new Intent(c, AccountsActivity.class)));
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                card.body.addView(row);
            }
            Account a = list.get(i);
            View tile = LayoutInflater.from(c).inflate(R.layout.item_account_tile, row, false);
            Ui.icon(tile.findViewById(R.id.icon), a.emoji != null ? a.emoji : a.type.emoji, Palette.orDefault(a.color, a.id), true);
            ((TextView) tile.findViewById(R.id.title)).setText(a.name);
            long total = s.ledger.accountTotal(a.id);
            TextView amt = tile.findViewById(R.id.amount);
            amt.setText(Money.format(total));
            if (total < 0) amt.setTextColor(Ui.color(c, R.color.expense));
            tile.setOnClickListener(v -> {
                Intent in = new Intent(c, AccountDetailActivity.class);
                in.putExtra(AccountDetailActivity.EXTRA_ID, a.id);
                startActivity(in);
            });
            row.addView(tile);
        }
        if (row != null && row.getChildCount() == 1) {
            View spacer = new View(c);
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        }
    }

    private void totalBalance(Snapshot s, Context c, Cycle cycle) {
        if (s.accounts.isEmpty()) return;
        long invValue = 0;
        int invUnknown = 0;
        for (Holding h : s.holdings) {
            if (h.closed) continue;
            Snapshot.HoldingStats hs = s.holdingStats(h);
            if (hs.unknown) invUnknown++; // left out, and said so (R10)
            else invValue += hs.value;
        }
        long cash = s.ledger.total();
        long held = s.ledger.fundTotal(Fund.HELD);
        long lentOut = s.totalLentOutstanding();
        Cards.Card card = Cards.add(content, "Total balance", null, null);
        Cards.big(card.body, Money.format(cash), cash < 0 ? Ui.color(c, R.color.expense) : 0);

        LocalDate to = s.today.isBefore(cycle.end) ? s.today : cycle.end;
        if (!to.isBefore(cycle.start)) {
            long[] series = s.dailyTotals(cycle.start, to);
            String[] labels = new String[series.length];
            for (int i = 0; i < series.length; i++) labels[i] = Ui.shortDate(cycle.start.plusDays(i));
            if (series.length > 1) {
                long change = series[series.length - 1] - series[0];
                TextView ch = Ui.text(c, Money.signed(change) + " this cycle", 13.5f, R.color.text_secondary);
                ch.setTextColor(Ui.signColor(c, change));
                card.body.addView(ch);
                LineChartView chart = new LineChartView(c);
                chart.setData(series, labels, series.length - 1);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 170));
                lp.topMargin = Ui.dp(c, 10);
                card.body.addView(chart, lp);
            }
        }

        long monthly = s.ledger.fundTotal(Fund.MONTHLY);
        long savings = s.ledger.fundTotal(Fund.SAVINGS);
        long reserve = s.ledger.fundTotal(Fund.INVEST);
        Cards.stackBar(card.body, new long[]{monthly, savings, reserve, invValue},
                new int[]{Palette.LEFT, Palette.SAVED, Palette.INDIGO, Palette.INVESTED});
        Cards.legend(card.body, Palette.LEFT, "Monthly money", Money.format(monthly), monthly < 0 ? Ui.color(c, R.color.expense) : 0);
        Cards.legend(card.body, Palette.SAVED, "Savings", Money.format(savings), 0);
        Cards.legend(card.body, Palette.INDIGO, "Invest reserve", Money.format(reserve), 0);
        Cards.legend(card.body, Palette.INVESTED, "Investments (value)", Money.format(invValue), 0);
        if (held != 0) Cards.legend(card.body, Palette.TEAL, "Others' money in your accounts", Money.format(held), 0);
        if (lentOut > 0) Cards.legend(card.body, Palette.ORANGE, "Lent out (to get back)", Money.format(lentOut), 0);
        card.body.addView(Ui.divider(c));
        Cards.legend(card.body, 0, "Net worth", Money.format(cash - held + invValue + lentOut), 0);
        if (held != 0) Cards.note(card.body, "Net worth excludes others' money and includes what people owe you.");
        if (invUnknown > 0) {
            Cards.warning(card.body, "⚠ Incomplete: " + invUnknown + (invUnknown == 1 ? " investment's value is" : " investments' values are")
                    + " unknown and left out of net worth. Enter what's left under Investments.");
        }
        if (!s.planned.isEmpty()) {
            Cards.legend(card.body, 0, "Cash after " + s.planned.size() + " planned "
                    + (s.planned.size() == 1 ? "entry" : "entries"), Money.format(s.projected.total()), 0);
            Cards.note(card.body, "Balances are as of today. Entries dated later count only from their date.");
        }
    }

    // ------------------------------------------------------------------ things to check

    private void reviews(Snapshot s, Context c) {
        if (s.config.pendingRepairFrom != null) pendingCorrection(s, c);
        List<Txn> auto = s.unverified();
        if (!auto.isEmpty()) {
            Cards.Card card = Cards.add(content, "Recorded automatically: please check",
                    auto.size() + (auto.size() == 1 ? " entry" : " entries"), null);
            Cards.note(card.body, "A due date isn't proof the payment went through. Tap one if it didn't happen.");
            for (int i = 0; i < Math.min(5, auto.size()); i++) {
                Txn t = auto.get(i);
                Cards.Row r = TxnDisplay.add(card.body, t, s, true);
                r.root.setOnClickListener(v -> unverifiedMenu(t));
            }
            if (auto.size() > 5) Cards.note(card.body, "…and " + (auto.size() - 5) + " more (Transactions → To check).");
            new Form(c, card.body).button("All of these happened", false, v -> Bg.run(requireActivity(), () -> {
                Repository.of(c.getApplicationContext()).confirmAllUnverified();
                return true;
            }, ok -> refresh(), e -> Ui.info(requireContext(), "Couldn't confirm them", String.valueOf(e.getMessage()))));
        }

        List<Txn> review = s.needingReview();
        if (!review.isEmpty()) {
            Cards.Card card = Cards.add(content, "Entries to review after the update",
                    review.size() + (review.size() == 1 ? " entry" : " entries"), null);
            Cards.note(card.body, "Dated after the update day (they now count only from their date), automatic entries "
                    + "from the old version that couldn't be classified, or investment entries whose order within a day came "
                    + "from an older before/after answer. Open one and save it to mark it reviewed (for an investment entry "
                    + "you're asked where it goes among that day's entries).");
            for (int i = 0; i < Math.min(5, review.size()); i++) TxnDisplay.add(card.body, review.get(i), s, true);
        }

        for (Holding h : s.holdings) {
            if (h.closed) continue;
            Snapshot.HoldingStats hs = s.holdingStats(h);
            if (!hs.needsReview && !hs.unknown) continue;
            Cards.Card card = Cards.add(content, "Investment value to check", null, null);
            Cards.row(card.body, h.type.emoji, Palette.PURPLE, h.name, hs.unknown
                    ? (hs.unknownSince != null
                            ? "Part was withdrawn and what's left is unknown. Enter its current value."
                            : "More was withdrawn than its last value, so its value is unknown. Enter what's left.")
                    : "A value carried over from the old version is negative. Enter its real current value.", null, 0, v -> {
                        Intent i = new Intent(c, HoldingDetailActivity.class);
                        i.putExtra(HoldingDetailActivity.EXTRA_ID, h.id);
                        startActivity(i);
                    });
        }

        Settings st = Settings.of(c);
        if (st.autoBackup()) {
            String problem = st.lastBackupError();
            if (problem == null && AutoBackup.isDue(c)) problem = AutoBackup.blocker(c);
            if (problem != null) {
                Cards.Card card = Cards.add(content, "Backup needs attention", null,
                        v -> startActivity(new Intent(c, SettingsActivity.class)));
                Cards.warning(card.body, "⚠ " + problem + " Tap to open Settings → Backups.");
            }
        }
    }

    /**
     * R8: a correction to the automatic moves to Savings is stored but blocked by a closed account.
     * Names the account (this screen is behind the app lock) and says how to let it through.
     */
    private void pendingCorrection(Snapshot s, Context c) {
        Cards.Card card = Cards.add(content, "A Savings correction is waiting", null, null);
        TextView msg = Cards.warning(card.body, "⚠ An entry in a finished salary cycle (from "
                + Ui.date(s.config.pendingRepairFrom) + ") changes how much was moved to Savings, but the correction "
                + "would change a closed account, so it hasn't been applied yet. It is kept until it can be.");
        Context app = c.getApplicationContext();
        Bg.run(requireActivity(), () -> Repository.of(app).pendingRepair(), p -> {
            if (!isAdded() || p == null || p.blockingAccounts.isEmpty()) return;
            msg.setText("⚠ An entry in a finished salary cycle (from " + Ui.date(p.from) + ") changes how much was moved to "
                    + "Savings, but the correction would change " + String.join(", ", p.blockingAccounts)
                    + ", which " + (p.blockingAccounts.size() == 1 ? "is" : "are") + " closed. Reopen "
                    + (p.blockingAccounts.size() == 1 ? "it" : "them") + " (Accounts → Closed): the correction is applied "
                    + "right away. Then check each fund before closing again.");
        }, e -> { /* the general message above still stands */ });
    }

    private void unverifiedMenu(Txn t) {
        Context app = requireContext().getApplicationContext();
        CharSequence[] items = {"It happened", "It didn't happen: remove it", "Edit it"};
        Ui.pick(requireContext(), Money.format(t.amount) + " · " + Ui.shortDate(t.date), items, w -> {
            if (w == 2) {
                Intent i = new Intent(requireContext(), EditTransactionActivity.class);
                i.putExtra(EditTransactionActivity.EXTRA_ID, t.id);
                startActivity(i);
                return;
            }
            Bg.run(requireActivity(), () -> {
                if (w == 0) {
                    Repository.of(app).confirmTxn(t.id);
                    return Repository.MarkResult.RECORDED;
                }
                return Repository.of(app).removeUnverified(t.id);
            }, res -> {
                if (res == Repository.MarkResult.STALE) {
                    Ui.toast(requireContext(), "It was already confirmed, so it was kept.");
                } else if (res == Repository.MarkResult.MISSING) {
                    Ui.toast(requireContext(), "That entry no longer exists.");
                }
                refresh();
            }, e -> Ui.info(requireContext(), "Couldn't change it", String.valueOf(e.getMessage())));
        });
    }

    private void people(Snapshot s, Context c) {
        if (s.persons.isEmpty()) return;
        long owed = s.totalLentOutstanding();
        long held = s.ledger.fundTotal(Fund.HELD);
        Cards.Card card = Cards.add(content, "People & loans", null, v -> startActivity(new Intent(c, PeopleActivity.class)));
        Cards.legend(card.body, Palette.ORANGE, "Others owe you", Money.format(owed), owed > 0 ? Ui.color(c, R.color.income) : 0);
        Cards.legend(card.body, Palette.TEAL, "Others' money you hold", Money.format(held), 0);
        int shown = 0;
        for (com.kshitij.accounttracker.data.entity.Person p : s.persons) {
            if (p.archived) continue;
            if (s.owedBy(p.id) == 0 && s.heldFor(p.id, null) == 0) continue;
            PeopleActivity.row(card.body, s, p);
            if (++shown >= 4) break;
        }
    }

    private void scheduled(Snapshot s, Context c) {
        List<RecurringRule> due = new ArrayList<>();
        List<RecurringRule> upcoming = new ArrayList<>();
        LocalDate horizon = s.today.plusDays(10);
        for (RecurringRule r : s.rules) {
            if (!r.active) continue;
            if (!r.nextDue.isAfter(s.today) && !r.autoPost) due.add(r);
            else if (r.nextDue.isAfter(s.today) && !r.nextDue.isAfter(horizon)) upcoming.add(r);
        }
        Cards.Card card = Cards.add(content, "Scheduled payments", due.isEmpty() ? "Next 10 days" : due.size() + " waiting for you",
                v -> startActivity(new Intent(c, RecurringActivity.class)));
        if (s.rules.isEmpty()) {
            Cards.note(card.body, "Add your SIPs, RDs, rent, subscriptions and salary once; they'll be posted automatically on their dates.");
            return;
        }
        for (RecurringRule r : due) {
            Cards.Row row = Cards.row(card.body, RecurringActivity.emoji(r, s), RecurringActivity.color(r), r.name,
                    "Due " + Ui.dayLabel(r.nextDue, s.today) + " · tap to mark it", Money.format(r.amount),
                    Ui.color(c, R.color.warning), v -> ScheduleActions.menu(requireActivity(), s, r, this::refresh));
            row.second("waiting", Ui.color(c, R.color.warning));
        }
        for (RecurringRule r : upcoming) {
            Cards.row(card.body, RecurringActivity.emoji(r, s), RecurringActivity.color(r), r.name,
                    Ui.dayLabel(r.nextDue, s.today) + (r.autoPost ? " · auto" : " · will ask you"),
                    Money.format(r.amount), 0, v -> ScheduleActions.menu(requireActivity(), s, r, this::refresh));
        }
        if (due.isEmpty() && upcoming.isEmpty()) Cards.note(card.body, "Nothing due in the next 10 days.");
    }

    private void budgets(Snapshot s, Context c) {
        if (s.budgets.isEmpty()) return;
        Cards.Card card = Cards.add(content, "Budgets", "Active", v -> main().selectTab(R.id.nav_budgets));
        int shown = 0;
        for (Budget b : s.budgets) {
            BudgetProgress p = s.progress(b);
            if (!p.period.contains(s.today)) continue;
            BudgetsFragment.progressRow(card.body, s, b, p, null);
            if (++shown >= 4) break;
        }
        if (shown == 0) Cards.note(card.body, "No budget is running today.");
    }

    private void categories(Snapshot s, Context c, Cycle cycle) {
        Map<Category, Long> br = s.expenseBreakdown(cycle);
        if (br.isEmpty()) return;
        Cards.Card card = Cards.add(content, "Categories", "Expenses this cycle", v -> main().selectTab(R.id.nav_analytics));
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        DonutChartView donut = new DonutChartView(c);
        long[] vals = new long[br.size()];
        int[] cols = new int[br.size()];
        long total = 0;
        int i = 0;
        for (Map.Entry<Category, Long> e : br.entrySet()) {
            vals[i] = e.getValue();
            cols[i] = Palette.orDefault(e.getKey().color, e.getKey().id);
            total += e.getValue();
            i++;
        }
        donut.setData(vals, cols, Money.compact(total), "Expenses");
        row.addView(donut, new LinearLayout.LayoutParams(Ui.dp(c, 120), Ui.dp(c, 120)));
        LinearLayout legend = new LinearLayout(c);
        legend.setOrientation(LinearLayout.VERTICAL);
        legend.setPadding(Ui.dp(c, 14), 0, 0, 0);
        int n = 0;
        for (Map.Entry<Category, Long> e : br.entrySet()) {
            Cards.legend(legend, Palette.orDefault(e.getKey().color, e.getKey().id), e.getKey().name,
                    Money.format(e.getValue()), Ui.color(c, R.color.expense));
            if (++n >= 5) break;
        }
        row.addView(legend, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.body.addView(row);
    }
}
