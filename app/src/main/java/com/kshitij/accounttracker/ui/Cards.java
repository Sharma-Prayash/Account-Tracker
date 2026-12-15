package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.kshitij.accounttracker.R;

/** Builders for the white rounded cards and list rows used on every screen. */
public final class Cards {
    private Cards() {}

    public static final class Card {
        public final View root;
        public final LinearLayout body;
        public final TextView title;
        public final TextView subtitle;
        public final ImageView chevron;

        Card(View root) {
            this.root = root;
            body = root.findViewById(R.id.body);
            title = root.findViewById(R.id.title);
            subtitle = root.findViewById(R.id.subtitle);
            chevron = root.findViewById(R.id.chevron);
        }

        public void setSubtitle(String s) {
            subtitle.setText(s);
            subtitle.setVisibility(s == null ? View.GONE : View.VISIBLE);
        }
    }

    public static Card add(LinearLayout parent, String title, String subtitle, View.OnClickListener open) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.view_card, parent, false);
        Card c = new Card(v);
        c.title.setText(title);
        c.setSubtitle(subtitle);
        if (open != null) {
            c.chevron.setVisibility(View.VISIBLE);
            v.findViewById(R.id.header).setOnClickListener(open);
        }
        if (title == null) v.findViewById(R.id.header).setVisibility(View.GONE);
        parent.addView(v);
        return c;
    }

    public static final class Row {
        public final View root;
        public final TextView icon;
        public final TextView title;
        public final TextView subtitle;
        public final TextView amount;
        public final TextView amount2;

        Row(View v) {
            root = v;
            icon = v.findViewById(R.id.icon);
            title = v.findViewById(R.id.title);
            subtitle = v.findViewById(R.id.subtitle);
            amount = v.findViewById(R.id.amount);
            amount2 = v.findViewById(R.id.amount2);
        }

        public Row sub(String s) {
            subtitle.setText(s);
            subtitle.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
            return this;
        }

        public Row second(String s, int color) {
            amount2.setText(s);
            amount2.setVisibility(s == null ? View.GONE : View.VISIBLE);
            if (color != 0) amount2.setTextColor(color);
            return this;
        }
    }

    public static Row inflateRow(Context c, LinearLayout parent) {
        return new Row(LayoutInflater.from(c).inflate(R.layout.item_row, parent, false));
    }

    public static Row row(LinearLayout parent, String emoji, int color, String title, String subtitle,
                          String amount, int amountColor, View.OnClickListener click) {
        Context c = parent.getContext();
        Row r = inflateRow(c, parent);
        if (emoji == null && color == 0) r.icon.setVisibility(View.GONE);
        else Ui.icon(r.icon, emoji, color, false);
        r.title.setText(title);
        r.sub(subtitle);
        r.amount.setText(amount == null ? "" : amount);
        if (amountColor != 0) r.amount.setTextColor(amountColor);
        if (click != null) r.root.setOnClickListener(click);
        else r.root.setBackground(null);
        parent.addView(r.root);
        return r;
    }

    public static View progress(LinearLayout parent, String emoji, int color, String title, String right,
                                float fraction, int barColor, String subtitle, View.OnClickListener click) {
        Context c = parent.getContext();
        View v = LayoutInflater.from(c).inflate(R.layout.item_progress, parent, false);
        TextView icon = v.findViewById(R.id.icon);
        if (emoji == null) icon.setVisibility(View.GONE);
        else Ui.icon(icon, emoji, color, false);
        ((TextView) v.findViewById(R.id.title)).setText(title);
        ((TextView) v.findViewById(R.id.amount)).setText(right);
        TextView sub = v.findViewById(R.id.subtitle);
        sub.setText(subtitle);
        sub.setVisibility(subtitle == null ? View.GONE : View.VISIBLE);
        LinearProgressIndicator p = v.findViewById(R.id.progress);
        p.setProgress(Math.round(Math.max(0f, Math.min(1f, fraction)) * 1000));
        p.setIndicatorColor(barColor);
        p.setTrackColor(Ui.color(c, R.color.chip_bg));
        if (click != null) v.setOnClickListener(click);
        else v.setBackground(null);
        parent.addView(v);
        return v;
    }

    /** "● Label ............ ₹1,234" line used in chart legends. */
    public static View legend(LinearLayout parent, int dotColor, String label, String value, int valueColor) {
        Context c = parent.getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 4));
        if (dotColor != 0) {
            View dot = new View(c);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(dotColor);
            dot.setBackground(g);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(c, 10), Ui.dp(c, 10));
            dlp.rightMargin = Ui.dp(c, 10);
            row.addView(dot, dlp);
        }
        TextView l = Ui.text(c, label, 14.5f, R.color.text_primary);
        row.addView(l, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = Ui.text(c, value, 14.5f, R.color.text_primary);
        if (valueColor != 0) v.setTextColor(valueColor);
        row.addView(v);
        parent.addView(row);
        return row;
    }

    public static TextView note(LinearLayout parent, String text) {
        Context c = parent.getContext();
        TextView t = Ui.text(c, text, 13, R.color.text_secondary);
        t.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 4));
        parent.addView(t);
        return t;
    }

    public static TextView warning(LinearLayout parent, String text) {
        Context c = parent.getContext();
        TextView t = Ui.text(c, text, 13.5f, R.color.warning);
        t.setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 4));
        parent.addView(t);
        return t;
    }

    public static TextView big(LinearLayout parent, String text, int color) {
        Context c = parent.getContext();
        TextView t = Ui.text(c, text, 28, R.color.text_primary);
        if (color != 0) t.setTextColor(color);
        parent.addView(t);
        return t;
    }

    /** Horizontal bar split into coloured parts (used for the fund split). */
    public static void stackBar(LinearLayout parent, long[] values, int[] colors) {
        // Privacy mode: proportions would reveal the hidden amounts.
        if (com.kshitij.accounttracker.domain.Money.masked()) return;
        Context c = parent.getContext();
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 10));
        lp.topMargin = Ui.dp(c, 8);
        lp.bottomMargin = Ui.dp(c, 6);
        bar.setLayoutParams(lp);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(Ui.dp(c, 5));
        bg.setColor(Ui.color(c, R.color.chip_bg));
        bar.setBackground(bg);
        bar.setClipToOutline(true);
        long total = 0;
        for (long v : values) total += Math.max(0, v);
        if (total > 0) {
            for (int i = 0; i < values.length; i++) {
                if (values[i] <= 0) continue;
                View seg = new View(c);
                seg.setBackgroundTintList(null);
                seg.setBackgroundColor(colors[i]);
                bar.addView(seg, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (float) values[i] / total));
            }
        }
        parent.addView(bar);
    }

    public static void empty(LinearLayout parent, String text) {
        TextView t = note(parent, text);
        t.setGravity(android.view.Gravity.CENTER);
        int p = Ui.dp(parent.getContext(), 12);
        t.setPadding(p, p, p, p);
    }

    public static ColorStateList tint(int c) {
        return ColorStateList.valueOf(c);
    }
}
