package com.kshitij.accounttracker.domain;

public enum AccountType {
    BANK("Bank account", "🏦"),
    CASH("Cash", "💵"),
    CARD("Credit card", "💳"),
    WALLET("E-wallet / UPI", "📱"),
    OTHER("Other", "👛");

    public final String label;
    public final String emoji;

    AccountType(String label, String emoji) {
        this.label = label;
        this.emoji = emoji;
    }
}
