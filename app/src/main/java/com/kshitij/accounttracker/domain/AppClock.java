package com.kshitij.accounttracker.domain;

import java.time.Clock;
import java.time.LocalDate;

/**
 * The one source of "today" and "now" for the whole app. Every balance, cycle boundary and due
 * date is computed against this clock, so tests can freeze it on a chosen date and every screen
 * agrees on which day it is.
 */
public final class AppClock {
    private static volatile Clock clock = Clock.systemDefaultZone();

    private AppClock() {}

    public static LocalDate today() {
        return LocalDate.now(clock);
    }

    public static long nowMillis() {
        return clock.millis();
    }

    public static Clock clock() {
        return clock;
    }

    /** For tests: freeze or move the clock. {@code null} restores the system clock. */
    public static void set(Clock c) {
        clock = c == null ? Clock.systemDefaultZone() : c;
    }
}
