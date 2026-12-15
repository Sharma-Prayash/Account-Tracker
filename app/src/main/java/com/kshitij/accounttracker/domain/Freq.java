package com.kshitij.accounttracker.domain;

public enum Freq {
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly"),
    YEARLY("Yearly");

    public final String label;

    Freq(String label) {
        this.label = label;
    }
}
