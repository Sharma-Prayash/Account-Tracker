package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.text.InputType;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.domain.Money;

import java.util.function.IntConsumer;

/** Builds form screens from a few reusable pieces instead of one XML file per form. */
public final class Form {
    private final Context c;
    private final LinearLayout parent;
    private final LayoutInflater inf;

    public Form(Context c, LinearLayout parent) {
        this.c = c;
        this.parent = parent;
        this.inf = LayoutInflater.from(c);
    }

    // ------------------------------------------------------------------ text fields

    public static final class Field {
        public final TextInputLayout layout;
        public final TextInputEditText edit;

        Field(TextInputLayout layout, TextInputEditText edit) {
            this.layout = layout;
            this.edit = edit;
        }

        public String text() {
            return edit.getText() == null ? "" : edit.getText().toString().trim();
        }

        public void set(String s) {
            edit.setText(s);
        }

        public void error(String e) {
            layout.setError(e);
            if (e != null) layout.requestFocus();
        }

        public void show(boolean show) {
            layout.setVisibility(show ? View.VISIBLE : View.GONE);
        }

        /** Parses the field as money; shows the error on the field and returns null if invalid. */
        public Long amount() {
            try {
                layout.setError(null);
                return Money.parse(text());
            } catch (NumberFormatException e) {
                error(e.getMessage());
                return null;
            }
        }

        /** Like {@link #amount()} but blank means 0. */
        public Long amountOrZero() {
            if (text().isEmpty()) {
                layout.setError(null);
                return 0L;
            }
            return amount();
        }
    }

    public Field text(String hint, int inputType) {
        TextInputLayout til = (TextInputLayout) inf.inflate(R.layout.field_text, parent, false);
        TextInputEditText e = til.findViewById(R.id.edit);
        til.setHint(hint);
        e.setInputType(inputType);
        parent.addView(til);
        return new Field(til, e);
    }

    public Field text(String hint) {
        return text(hint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    }

    public Field amount(String hint, boolean big) {
        Field f = text(hint + " (" + Money.symbol() + ")", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (big) f.edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        return f;
    }

    /** Read-only field that opens a chooser when tapped. */
    public Field picker(String hint, View.OnClickListener onClick) {
        Field f = text(hint, InputType.TYPE_NULL);
        f.edit.setFocusable(false);
        f.edit.setCursorVisible(false);
        f.edit.setKeyListener(null);
        f.edit.setOnClickListener(onClick);
        f.layout.setEndIconMode(TextInputLayout.END_ICON_CUSTOM);
        f.layout.setEndIconDrawable(R.drawable.ic_arrow_drop_down);
        f.layout.setEndIconOnClickListener(onClick);
        return f;
    }

    // ------------------------------------------------------------------ segmented choice

    public static final class Toggle {
        public final View root;
        public final MaterialButtonToggleGroup group;
        private final int[] ids;
        private IntConsumer listener;

        Toggle(View root, MaterialButtonToggleGroup group, int[] ids) {
            this.root = root;
            this.group = group;
            this.ids = ids;
            group.addOnButtonCheckedListener((g, id, checked) -> {
                if (!checked || listener == null) return;
                listener.accept(indexOf(id));
            });
        }

        private int indexOf(int id) {
            for (int i = 0; i < ids.length; i++) if (ids[i] == id) return i;
            return -1;
        }

        public int selected() {
            return indexOf(group.getCheckedButtonId());
        }

        public void select(int i) {
            if (i >= 0 && i < ids.length) group.check(ids[i]);
        }

        public void onChange(IntConsumer l) {
            listener = l;
        }

        public void show(boolean show) {
            root.setVisibility(show ? View.VISIBLE : View.GONE);
        }

        public void setEnabled(boolean enabled) {
            for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setEnabled(enabled);
        }
    }

    public Toggle toggle(String label, String... options) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(c, 12);
        box.setLayoutParams(blp);
        if (label != null) {
            TextView t = Ui.text(c, label, 13, R.color.text_secondary);
            t.setPadding(Ui.dp(c, 4), 0, 0, Ui.dp(c, 4));
            box.addView(t);
        }
        MaterialButtonToggleGroup g = new MaterialButtonToggleGroup(c);
        g.setSingleSelection(true);
        g.setSelectionRequired(true);
        int[] ids = new int[options.length];
        for (int i = 0; i < options.length; i++) {
            MaterialButton b = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            ids[i] = View.generateViewId();
            b.setId(ids[i]);
            b.setText(options[i]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, options.length > 3 ? 12 : 13.5f);
            b.setMaxLines(1);
            b.setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0);
            b.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            g.addView(b);
        }
        box.addView(g, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(box);
        Toggle t = new Toggle(box, g, ids);
        t.select(0);
        return t;
    }

    // ------------------------------------------------------------------ switches, labels, buttons

    public static final class Switch {
        public final View root;
        public final MaterialSwitch toggle;

        Switch(View root, MaterialSwitch toggle) {
            this.root = root;
            this.toggle = toggle;
        }

        public boolean on() {
            return toggle.isChecked();
        }

        public void set(boolean v) {
            toggle.setChecked(v);
        }

        public void show(boolean show) {
            root.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    public Switch toggleSwitch(String label, String help) {
        View v = inf.inflate(R.layout.field_switch, parent, false);
        ((TextView) v.findViewById(R.id.label)).setText(label);
        TextView h = v.findViewById(R.id.help);
        if (help != null) {
            h.setText(help);
            h.setVisibility(View.VISIBLE);
        }
        MaterialSwitch s = v.findViewById(R.id.toggle);
        v.setOnClickListener(x -> s.toggle());
        parent.addView(v);
        return new Switch(v, s);
    }

    public TextView section(String text) {
        TextView t = Ui.text(c, text, 14, R.color.primary);
        t.setPadding(Ui.dp(c, 4), Ui.dp(c, 20), 0, Ui.dp(c, 2));
        parent.addView(t);
        return t;
    }

    public TextView help(String text) {
        TextView t = Ui.text(c, text, 12.5f, R.color.text_secondary);
        t.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), 0);
        parent.addView(t);
        return t;
    }

    public MaterialButton button(String text, boolean primary, View.OnClickListener l) {
        MaterialButton b = primary
                ? new MaterialButton(c)
                : new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 52));
        lp.topMargin = Ui.dp(c, 16);
        b.setLayoutParams(lp);
        parent.addView(b);
        return b;
    }

    public MaterialButton dangerButton(String text, View.OnClickListener l) {
        MaterialButton b = button(text, false, l);
        b.setTextColor(Ui.color(c, R.color.expense));
        b.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.color(c, R.color.expense)));
        return b;
    }
}
