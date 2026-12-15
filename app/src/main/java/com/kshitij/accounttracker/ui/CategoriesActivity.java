package com.kshitij.accounttracker.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.domain.TxType;

import java.util.ArrayList;
import java.util.List;

public class CategoriesActivity extends ScrollActivity {
    private TxType kind = TxType.EXPENSE;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        fab.setVisibility(View.VISIBLE);
        fab.setOnClickListener(v -> {
            if (snap != null) edit(snap, null, null);
        });
    }

    @Override
    protected String screenTitle() {
        return "Categories";
    }

    @Override
    protected void render(Snapshot s) {
        Form f = new Form(this, content);
        Form.Toggle t = f.toggle(null, "Expense", "Income");
        t.select(kind == TxType.INCOME ? 1 : 0);
        t.onChange(i -> {
            kind = i == 1 ? TxType.INCOME : TxType.EXPENSE;
            reload();
        });

        Cards.Card card = Cards.add(content, kind == TxType.INCOME ? "Income categories" : "Expense categories",
                "Tap to edit · + to add", null);
        List<Category> archived = new ArrayList<>();
        for (Category c : s.categories) {
            if (c.kind != kind || c.parentId != null) continue;
            if (c.archived) {
                archived.add(c);
                continue;
            }
            row(card.body, s, c, false);
            for (Category sub : s.children.containsKey(c.id) ? s.children.get(c.id) : new ArrayList<Category>()) {
                if (sub.archived) archived.add(sub);
                else row(card.body, s, sub, true);
            }
        }
        for (Category c : s.categories) {
            if (c.kind == kind && c.parentId != null && c.archived && !archived.contains(c)) archived.add(c);
        }
        if (!archived.isEmpty()) {
            Cards.Card a = Cards.add(content, "Archived", "Kept for history. Tap to restore.", null);
            for (Category c : archived) row(a.body, s, c, false).root.setAlpha(0.6f);
        }
    }

    private Cards.Row row(LinearLayout parent, Snapshot s, Category c, boolean indent) {
        String sub = c.isSalary ? "Counts as salary" : (c.parentId == null && s.children.containsKey(c.id)
                ? s.childrenOf(c.id).size() + " subcategories" : null);
        Category top = s.topCategory(c.id);
        Cards.Row r = Cards.row(parent, c.emoji, Palette.orDefault(top != null ? top.color : c.color, c.id), c.name, sub, null, 0,
                v -> edit(s, c, null));
        if (indent) r.root.setPadding(Ui.dp(this, 28), r.root.getPaddingTop(), 0, r.root.getPaddingBottom());
        return r;
    }

    private void edit(Snapshot s, Category existing, Long parentPreset) {
        boolean editing = existing != null;
        Category c = editing ? existing : new Category();
        if (!editing) {
            c.kind = kind;
            c.parentId = parentPreset;
        }
        final Long[] parent = {c.parentId};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        box.setPadding(p, Ui.dp(this, 4), p, 0);
        Form f = new Form(this, box);
        Form.Field name = f.text("Name");
        if (editing) name.set(c.name);
        Form.Field emoji = f.text("Icon (emoji)", InputType.TYPE_CLASS_TEXT);
        emoji.set(c.emoji != null ? c.emoji : "🏷️");
        Form.Field parentF = f.picker("Inside (optional)", v -> {});
        parentF.set(parent[0] == null ? "Top level" : Pickers.categoryLabel(s, parent[0]));
        parentF.edit.setOnClickListener(v -> {
            List<Category> tops = new ArrayList<>();
            for (Category t : s.topLevel(c.kind)) if (t.id != c.id) tops.add(t);
            CharSequence[] items = new CharSequence[tops.size() + 1];
            items[0] = "Top level";
            for (int i = 0; i < tops.size(); i++) items[i + 1] = tops.get(i).emoji + "  " + tops.get(i).name;
            Ui.pick(this, "Inside", items, w -> {
                parent[0] = w == 0 ? null : tops.get(w - 1).id;
                parentF.set(w == 0 ? "Top level" : items[w].toString());
            });
        });
        boolean hasChildren = editing && s.children.containsKey(c.id);
        parentF.show(!hasChildren);
        Pickers.ColorRow color = Pickers.colors(box, c.color != 0 ? c.color : Palette.forIndex(s.categories.size()), null);
        Form.Switch salary = null;
        if (c.kind == TxType.INCOME) {
            salary = f.toggleSwitch("This is salary", "Salary can start a cycle early and is shown separately.");
            salary.set(c.isSalary);
        }
        Form.Switch archived = null;
        if (editing) {
            archived = f.toggleSwitch("Archived", "Hidden from pickers; past entries keep it.");
            archived.set(c.archived);
        }
        final Form.Switch fs = salary, fa = archived;
        NestedScrollView scroll = new NestedScrollView(this);
        scroll.addView(box);

        MaterialAlertDialogBuilder b = new SecureDialogBuilder(this)
                .setTitle(editing ? "Edit category" : "New category")
                .setView(scroll)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null);
        if (editing) b.setNeutralButton("Delete", null);
        AlertDialog dlg = b.create();
        dlg.setOnShowListener(x -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (name.text().isEmpty() || name.text().length() > 40) {
                    name.error("1–40 characters");
                    return;
                }
                c.name = name.text();
                c.emoji = emoji.text().isEmpty() ? "🏷️" : emoji.text();
                c.color = color.selected();
                c.parentId = parent[0];
                if (fs != null) c.isSalary = fs.on();
                if (fa != null) c.archived = fa.on();
                dlg.dismiss();
                save(() -> Repository.of(getApplicationContext()).saveCategory(c), false);
            });
            if (editing) {
                dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                    dlg.dismiss();
                    Bg.run(this, () -> Repository.of(getApplicationContext()).deleteOrArchiveCategory(c, s), deleted -> {
                        Ui.toast(this, deleted ? "Deleted" : "It's in use, so it was archived instead.");
                        reload();
                    });
                });
            }
        });
        dlg.show();
    }
}
