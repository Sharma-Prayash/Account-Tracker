package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Account;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.domain.Fund;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Choosers for accounts, categories, investments and colours. */
public final class Pickers {
    private Pickers() {}

    public static final String[] FUND_LABELS = {"Monthly", "Savings", "Invest reserve"};

    public static Fund fund(int index) {
        return Fund.values()[Math.max(0, Math.min(2, index))];
    }

    public static void account(Context c, Snapshot s, String title, Long exclude, Consumer<Account> onPick) {
        List<Account> list = new ArrayList<>();
        for (Account a : s.activeAccounts()) if (exclude == null || a.id != exclude) list.add(a);
        if (list.isEmpty()) {
            Ui.toast(c, "Add an account first (Dashboard → Accounts).");
            return;
        }
        CharSequence[] items = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Account a = list.get(i);
            items[i] = (a.emoji != null ? a.emoji : a.type.emoji) + "  " + a.name + "   " + Money.format(s.ledger.accountTotal(a.id));
        }
        Ui.pick(c, title, items, w -> onPick.accept(list.get(w)));
    }

    public static String accountLabel(Snapshot s, Long id) {
        if (id == null) return "";
        Account a = s.accountById.get(id);
        if (a == null) return "";
        return (a.emoji != null ? a.emoji : a.type.emoji) + "  " + a.name;
    }

    /** Top-level categories and their subcategories (indented). */
    public static void category(Context c, Snapshot s, TxType kind, boolean topOnly, Consumer<Category> onPick) {
        List<Category> list = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (Category top : s.topLevel(kind)) {
            list.add(top);
            labels.add(top.emoji + "  " + top.name);
            if (topOnly) continue;
            for (Category sub : s.childrenOf(top.id)) {
                list.add(sub);
                labels.add("        " + sub.emoji + "  " + sub.name);
            }
        }
        if (list.isEmpty()) {
            Ui.toast(c, "No categories. Add some in Categories.");
            return;
        }
        Ui.pick(c, kind == TxType.INCOME ? "Income category" : "Category", labels.toArray(new CharSequence[0]),
                w -> onPick.accept(list.get(w)));
    }

    public static String categoryLabel(Snapshot s, Long id) {
        Category k = s.category(id);
        if (k == null) return "";
        return k.emoji + "  " + s.categoryLabel(id);
    }

    public static void holding(Context c, Snapshot s, Consumer<Holding> onPick) {
        List<Holding> list = new ArrayList<>();
        for (Holding h : s.holdings) if (!h.closed) list.add(h);
        if (list.isEmpty()) {
            Ui.toast(c, "Add an investment first (Invest tab → +).");
            return;
        }
        CharSequence[] items = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) items[i] = list.get(i).type.emoji + "  " + list.get(i).name;
        Ui.pick(c, "Investment", items, w -> onPick.accept(list.get(w)));
    }

    public static String holdingLabel(Snapshot s, Long id) {
        if (id == null) return "";
        Holding h = s.holdingById.get(id);
        return h == null ? "" : h.type.emoji + "  " + h.name;
    }

    public static void person(Context c, Snapshot s, Consumer<com.kshitij.accounttracker.data.entity.Person> onPick) {
        List<com.kshitij.accounttracker.data.entity.Person> list = new ArrayList<>();
        for (com.kshitij.accounttracker.data.entity.Person p : s.persons) if (!p.archived) list.add(p);
        if (list.isEmpty()) {
            Ui.toast(c, "Add the person first (People → +).");
            return;
        }
        CharSequence[] items = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) items[i] = personLabel(s, list.get(i).id);
        Ui.pick(c, "Person", items, w -> onPick.accept(list.get(w)));
    }

    public static String personLabel(Snapshot s, Long id) {
        if (id == null) return "";
        com.kshitij.accounttracker.data.entity.Person p = s.personById.get(id);
        if (p == null) return "";
        return (p.emoji != null ? p.emoji : "🙂") + "  " + p.name;
    }

    /** Open loans, optionally only one person's. */
    public static void loan(Context c, Snapshot s, Long personId, Consumer<com.kshitij.accounttracker.data.entity.Loan> onPick) {
        List<com.kshitij.accounttracker.data.entity.Loan> list = new ArrayList<>();
        for (com.kshitij.accounttracker.data.entity.Loan l : s.loans) {
            if (l.closed) continue;
            if (personId != null && l.personId != personId) continue;
            list.add(l);
        }
        if (list.isEmpty()) {
            Ui.toast(c, "No open loans. Create one from People → person → Lend money.");
            return;
        }
        CharSequence[] items = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) {
            com.kshitij.accounttracker.data.entity.Loan l = list.get(i);
            items[i] = loanLabel(s, l.id) + "   owes " + Money.format(s.loanStatus(l).totalDue());
        }
        Ui.pick(c, "Loan", items, w -> onPick.accept(list.get(w)));
    }

    public static String loanLabel(Snapshot s, Long id) {
        if (id == null) return "";
        com.kshitij.accounttracker.data.entity.Loan l = s.loanById.get(id);
        if (l == null) return "";
        return s.personName(l.personId) + (l.title.isEmpty() ? "" : " · " + l.title);
    }

    /** A row of colour dots; returns a getter for the chosen colour. */
    public static final class ColorRow {
        private int selected;
        private final List<View> dots = new ArrayList<>();

        public int selected() {
            return selected;
        }
    }

    public static ColorRow colors(LinearLayout parent, int initial, IntConsumer onChange) {
        Context c = parent.getContext();
        ColorRow row = new ColorRow();
        row.selected = initial == 0 ? Palette.ALL[0] : initial;
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 4));
        for (int col : Palette.ALL) {
            View dot = new View(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(c, 34), Ui.dp(c, 34));
            lp.rightMargin = Ui.dp(c, 10);
            dot.setLayoutParams(lp);
            dot.setTag(col);
            dot.setContentDescription("Colour");
            dot.setOnClickListener(v -> {
                row.selected = col;
                paint(c, row);
                if (onChange != null) onChange.accept(col);
            });
            row.dots.add(dot);
            box.addView(dot);
        }
        hs.addView(box);
        parent.addView(hs);
        paint(c, row);
        return row;
    }

    private static void paint(Context c, ColorRow row) {
        for (View d : row.dots) {
            int col = (Integer) d.getTag();
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(col);
            if (col == row.selected) g.setStroke(Ui.dp(c, 3), Ui.color(c, R.color.text_primary));
            d.setBackground(g);
        }
    }
}
