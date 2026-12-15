package com.kshitij.accounttracker.ui;

import android.text.InputType;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Budget;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.domain.Money;
import com.kshitij.accounttracker.domain.TxType;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class EditBudgetActivity extends ScrollActivity {
    public static final String EXTRA_ID = "id";

    private Budget budget;
    private boolean editing;
    private Set<Long> cats = new LinkedHashSet<>();
    private LocalDate start = AppClock.today();
    private LocalDate end = AppClock.today().plusDays(6);

    @Override
    protected String screenTitle() {
        return getIntent().getLongExtra(EXTRA_ID, 0) != 0 ? "Edit budget" : "New budget";
    }

    @Override
    protected boolean renderOnce() {
        return true;
    }

    @Override
    protected void render(Snapshot s) {
        long id = getIntent().getLongExtra(EXTRA_ID, 0);
        budget = null;
        for (Budget b : s.budgets) if (b.id == id) budget = b;
        if (id != 0 && budget == null) {
            finish();
            return;
        }
        editing = budget != null;
        if (!editing) budget = new Budget();
        cats = new LinkedHashSet<>(budget.categorySet());
        if (budget.startDate != null) start = budget.startDate;
        if (budget.endDate != null) end = budget.endDate;

        Form f = new Form(this, content);
        Form.Field name = f.text("Budget name (e.g. Food, Goa trip)");
        if (editing) name.set(budget.name);
        Form.Field emoji = f.text("Icon (optional emoji)", InputType.TYPE_CLASS_TEXT);
        if (budget.emoji != null) emoji.set(budget.emoji);
        Form.Field limit = f.amount("Limit", true);
        if (editing) limit.set(Money.toInput(budget.limitAmount));

        Form.Field catField = f.picker("Categories", null);
        catField.set(label(s));
        catField.edit.setOnClickListener(v -> pickCategories(s, catField));
        f.help("Subcategories are included automatically. Leave empty to cover all expenses.");

        Form.Toggle period = f.toggle("Period", "Every salary cycle", "Custom dates");
        period.select(Budget.PERIOD_CUSTOM.equals(budget.period) ? 1 : 0);
        Form.Field startF = f.picker("From", v -> {});
        Form.Field endF = f.picker("To", v -> {});
        startF.edit.setOnClickListener(v -> Ui.pickDate(this, start, d -> {
            start = d;
            startF.set(Ui.date(d));
        }));
        endF.edit.setOnClickListener(v -> Ui.pickDate(this, end, d -> {
            end = d;
            endF.set(Ui.date(d));
        }));
        startF.set(Ui.date(start));
        endF.set(Ui.date(end));
        Runnable vis = () -> {
            boolean custom = period.selected() == 1;
            startF.show(custom);
            endF.show(custom);
        };
        period.onChange(i -> vis.run());
        vis.run();

        f.button(editing ? "Save changes" : "Create budget", true, v -> {
            if (name.text().isEmpty()) {
                name.error("Give it a name");
                return;
            }
            Long amt = limit.amount();
            if (amt == null) return;
            if (amt == 0) {
                limit.error("Set a limit above zero");
                return;
            }
            boolean custom = period.selected() == 1;
            if (custom && end.isBefore(start)) {
                endF.error("Must be after the start date");
                return;
            }
            budget.name = name.text();
            budget.emoji = emoji.text().isEmpty() ? null : emoji.text();
            budget.limitAmount = amt;
            budget.period = custom ? Budget.PERIOD_CUSTOM : Budget.PERIOD_CYCLE;
            budget.startDate = custom ? start : null;
            budget.endDate = custom ? end : null;
            budget.setCategorySet(cats);
            save(() -> {
                Repository.of(getApplicationContext()).saveBudget(budget);
                return null;
            }, true);
        });
        if (editing) {
            f.dangerButton("Delete budget", v -> Ui.confirm(this, "Delete this budget?",
                    "Your transactions are not affected.", "Delete", () -> save(() -> {
                        Repository.of(getApplicationContext()).deleteBudget(budget);
                        return null;
                    }, true)));
        }
    }

    private String label(Snapshot s) {
        if (cats.isEmpty()) return "All expenses";
        StringBuilder sb = new StringBuilder();
        for (Long id : cats) {
            Category k = s.category(id);
            if (k == null) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(k.emoji).append(' ').append(k.name);
        }
        return sb.toString();
    }

    private void pickCategories(Snapshot s, Form.Field field) {
        List<Category> tops = s.topLevel(TxType.EXPENSE);
        CharSequence[] items = new CharSequence[tops.size()];
        boolean[] checked = new boolean[tops.size()];
        for (int i = 0; i < tops.size(); i++) {
            items[i] = tops.get(i).emoji + "  " + tops.get(i).name;
            checked[i] = cats.contains(tops.get(i).id);
        }
        new SecureDialogBuilder(this)
                .setTitle("Categories in this budget")
                .setMultiChoiceItems(items, checked, (d, w, isChecked) -> checked[w] = isChecked)
                .setPositiveButton("OK", (d, w) -> {
                    cats.clear();
                    for (int i = 0; i < tops.size(); i++) if (checked[i]) cats.add(tops.get(i).id);
                    field.set(label(s));
                })
                .setNeutralButton("All expenses", (d, w) -> {
                    cats.clear();
                    field.set(label(s));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
