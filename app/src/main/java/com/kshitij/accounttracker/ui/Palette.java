package com.kshitij.accounttracker.ui;

/** Colours for account/category icons and chart segments (Trackwallet-like saturated tones). */
public final class Palette {
    public static final int GREEN = 0xFF22B573;
    public static final int BLUE = 0xFF3B82F6;
    public static final int RED = 0xFFEF4444;
    public static final int ORANGE = 0xFFF97316;
    public static final int PURPLE = 0xFF8B5CF6;
    public static final int PINK = 0xFFEC4899;
    public static final int TEAL = 0xFF14B8A6;
    public static final int YELLOW = 0xFFEAB308;
    public static final int INDIGO = 0xFF6366F1;
    public static final int CYAN = 0xFF06B6D4;
    public static final int LIME = 0xFF84CC16;
    public static final int SLATE = 0xFF64748B;

    public static final int[] ALL = {GREEN, BLUE, RED, ORANGE, PURPLE, PINK, TEAL, YELLOW, INDIGO, CYAN, LIME, SLATE};

    /** Chart colours for Spent / Invested / Saved / Left. */
    public static final int SPENT = RED;
    public static final int INVESTED = PURPLE;
    public static final int SAVED = GREEN;
    public static final int LEFT = BLUE;

    private Palette() {}

    public static int forIndex(long i) {
        return ALL[(int) (Math.abs(i) % ALL.length)];
    }

    public static int orDefault(int c, long seed) {
        return c == 0 ? forIndex(seed) : c;
    }
}
