package com.kshitij.accounttracker.ui;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.kshitij.accounttracker.domain.AppClock;
import com.kshitij.accounttracker.R;
import com.kshitij.accounttracker.domain.Money;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Small UI helpers shared by every screen. */
public final class Ui {
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_Y = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static int color(Context c, int res) {
        return ContextCompat.getColor(c, res);
    }

    /** Emoji on a solid coloured circle (or rounded square for accounts), like Trackwallet. */
    public static void icon(TextView tv, String emoji, int color, boolean square) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        if (square) g.setCornerRadius(dp(tv.getContext(), 12));
        else g.setShape(GradientDrawable.OVAL);
        tv.setBackground(g);
        tv.setText(emoji == null || emoji.trim().isEmpty() ? "•" : emoji);
    }

    public static String date(LocalDate d) {
        return d == null ? "—" : d.format(FULL);
    }

    public static String shortDate(LocalDate d) {
        if (d == null) return "—";
        return d.getYear() == AppClock.today().getYear() ? d.format(SHORT) : d.format(SHORT_Y);
    }

    public static String dayLabel(LocalDate d, LocalDate today) {
        if (d.equals(today)) return "Today";
        if (d.equals(today.minusDays(1))) return "Yesterday";
        if (d.equals(today.plusDays(1))) return "Tomorrow";
        return d.getYear() == today.getYear() ? d.format(DAY) : d.format(FULL);
    }

    public static String ordinal(int n) {
        if (n % 100 >= 11 && n % 100 <= 13) return n + "th";
        switch (n % 10) {
            case 1:
                return n + "st";
            case 2:
                return n + "nd";
            case 3:
                return n + "rd";
            default:
                return n + "th";
        }
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_LONG).show();
    }

    public static void confirm(Context c, String title, String msg, String yes, Runnable onYes) {
        new SecureDialogBuilder(c)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton(yes, (d, w) -> onYes.run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void info(Context c, String title, String msg) {
        new SecureDialogBuilder(c).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    public static void pick(Context c, String title, CharSequence[] items, IntConsumer onPick) {
        new SecureDialogBuilder(c)
                .setTitle(title)
                .setItems(items, (d, which) -> onPick.accept(which))
                .show();
    }

    public static void pickDate(Context c, LocalDate initial, Consumer<LocalDate> onPick) {
        LocalDate d = initial == null ? AppClock.today() : initial;
        DatePickerDialog dlg = new DatePickerDialog(c, (view, y, m, day) -> onPick.accept(LocalDate.of(y, m + 1, day)),
                d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth());
        SecureDialogBuilder.secure(dlg);
        dlg.show();
    }

    /** Dialog with one amount field. Validates strictly before calling back. */
    public static void askAmount(Context c, String title, String message, Long initial, Consumer<Long> onOk) {
        View v = LayoutInflater.from(c).inflate(R.layout.field_text, null, false);
        TextInputLayout til = (TextInputLayout) v;
        TextInputEditText e = v.findViewById(R.id.edit);
        til.setHint("Amount (" + Money.symbol() + ")");
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (initial != null) e.setText(Money.toInput(initial));
        LinearLayout wrap = new LinearLayout(c);
        int p = dp(c, 20);
        wrap.setPadding(p, 0, p, 0);
        wrap.addView(v);
        androidx.appcompat.app.AlertDialog dlg = new SecureDialogBuilder(c)
                .setTitle(title)
                .setMessage(message)
                .setView(wrap)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dlg.setOnShowListener(x -> dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            try {
                long amt = Money.parse(String.valueOf(e.getText()));
                dlg.dismiss();
                onOk.accept(amt);
            } catch (NumberFormatException ex) {
                til.setError(ex.getMessage());
            }
        }));
        dlg.show();
    }

    public static void askText(Context c, String title, String hint, String initial, int inputType, Consumer<String> onOk) {
        View v = LayoutInflater.from(c).inflate(R.layout.field_text, null, false);
        TextInputLayout til = (TextInputLayout) v;
        TextInputEditText e = v.findViewById(R.id.edit);
        til.setHint(hint);
        e.setInputType(inputType);
        if (initial != null) e.setText(initial);
        LinearLayout wrap = new LinearLayout(c);
        int p = dp(c, 20);
        wrap.setPadding(p, 0, p, 0);
        wrap.addView(v);
        new SecureDialogBuilder(c)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("OK", (d, w) -> onOk.accept(String.valueOf(e.getText()).trim()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static TextView text(Context c, String s, float sp, int colorRes) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color(c, colorRes));
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        lp.topMargin = dp(c, 8);
        lp.bottomMargin = dp(c, 8);
        v.setLayoutParams(lp);
        v.setBackgroundColor(color(c, R.color.divider));
        return v;
    }

    /** Colour for an amount: income green, expense red, otherwise default text. */
    public static int signColor(Context c, long v) {
        if (v > 0) return color(c, R.color.income);
        if (v < 0) return color(c, R.color.expense);
        return color(c, R.color.text_primary);
    }

    /** A percentage; hidden in privacy mode, since ratios reveal hidden amounts too. */
    public static String pct(double v) {
        if (Money.masked()) return "•••";
        return String.format(Locale.ENGLISH, Math.abs(v) >= 10 ? "%.0f%%" : "%.1f%%", v);
    }
}
