package com.kshitij.accounttracker.domain;

/**
 * Money is stored as a {@code long} number of paise (1/100 of the currency unit) so no rounding
 * error can ever creep into the ledger. This class formats it with Indian digit grouping
 * (1,23,45,678.00) and parses user input strictly.
 */
public final class Money {
    /** Largest amount accepted from input: 100 crore. */
    public static final long MAX_INPUT = 1_000_000_000L * 100L;

    private static volatile String symbol = "₹";
    /** Privacy mode: every displayed amount is replaced by {@link #HIDDEN}. Exports are never masked. */
    private static volatile boolean masked;
    public static final String HIDDEN = "•••••";

    private Money() {}

    public static void setSymbol(String s) {
        symbol = (s == null || s.trim().isEmpty()) ? "₹" : s.trim();
    }

    public static String symbol() {
        return symbol;
    }

    public static void setMasked(boolean m) {
        masked = m;
    }

    public static boolean masked() {
        return masked;
    }

    /** "₹1,23,456.78", or "-₹500.00" for negatives. Masked in privacy mode. */
    public static String format(long paise) {
        if (masked) return symbol + HIDDEN;
        return formatRaw(paise);
    }

    /** Like {@link #format} but never masked (validation messages the user asked for, exports). */
    public static String formatRaw(long paise) {
        return (paise < 0 ? "-" : "") + symbol + plain(Math.abs(paise));
    }

    /** "+₹500.00" / "-₹500.00": used for transaction rows and changes. Masked in privacy mode. */
    public static String signed(long paise) {
        if (masked) return symbol + HIDDEN;
        return (paise < 0 ? "-" : "+") + symbol + plain(Math.abs(paise));
    }

    /** "1,23,456.78" for a non-negative amount. */
    public static String plain(long paise) {
        if (paise < 0) return "-" + plain(-paise);
        long rupees = paise / 100;
        long frac = paise % 100;
        return group(rupees) + "." + (frac < 10 ? "0" : "") + frac;
    }

    /** Compact form for chart axes and tight spaces: ₹950, ₹12.5K, ₹3.4L, ₹1.2Cr. */
    public static String compact(long paise) {
        if (masked) return symbol + HIDDEN;
        String sign = paise < 0 ? "-" : "";
        double v = Math.abs(paise) / 100.0;
        String body;
        if (v >= 1_00_00_000) body = trim(v / 1_00_00_000) + "Cr";
        else if (v >= 1_00_000) body = trim(v / 1_00_000) + "L";
        else if (v >= 1_000) body = trim(v / 1_000) + "K";
        else body = String.valueOf(Math.round(v));
        return sign + symbol + body;
    }

    private static String trim(double v) {
        double r = Math.round(v * 10) / 10.0;
        return (r == Math.floor(r)) ? String.valueOf((long) r) : String.valueOf(r);
    }

    /** Indian grouping: last three digits, then groups of two. */
    static String group(long n) {
        String s = Long.toString(n);
        if (s.length() <= 3) return s;
        String last3 = s.substring(s.length() - 3);
        String rest = s.substring(0, s.length() - 3);
        StringBuilder out = new StringBuilder();
        int i = rest.length();
        while (i > 2) {
            out.insert(0, "," + rest.substring(i - 2, i));
            i -= 2;
        }
        out.insert(0, rest.substring(0, i));
        return out + "," + last3;
    }

    /**
     * Parses "1,234.5", "₹ 1234", "1234.56" into paise. Rejects negatives, more than two decimals,
     * letters, and anything above {@link #MAX_INPUT}.
     *
     * @throws NumberFormatException with a user-readable message
     */
    public static long parse(String input) {
        if (input == null) throw new NumberFormatException("Enter an amount");
        String s = input.replace(symbol, "").replace(",", "").replace(" ", "").trim();
        if (s.isEmpty()) throw new NumberFormatException("Enter an amount");
        if (!s.matches("\\d{1,12}(\\.\\d{0,2})?")) throw new NumberFormatException("Invalid amount");
        String[] parts = s.split("\\.", -1);
        long rupees = Long.parseLong(parts[0]);
        long frac = 0;
        if (parts.length == 2 && !parts[1].isEmpty()) {
            String f = parts[1].length() == 1 ? parts[1] + "0" : parts[1];
            frac = Long.parseLong(f);
        }
        long paise = rupees * 100 + frac;
        if (paise > MAX_INPUT) throw new NumberFormatException("Amount is too large");
        return paise;
    }

    /** Value for an input field: whole amounts without decimals, otherwise two decimals. */
    public static String toInput(long paise) {
        long abs = Math.abs(paise);
        if (abs % 100 == 0) return Long.toString(abs / 100);
        long frac = abs % 100;
        return (abs / 100) + "." + (frac < 10 ? "0" : "") + frac;
    }
}
