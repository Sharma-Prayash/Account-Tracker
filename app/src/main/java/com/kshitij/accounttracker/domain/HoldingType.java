package com.kshitij.accounttracker.domain;

public enum HoldingType {
    MUTUAL_FUND("Mutual fund / SIP", "📈"),
    RD("Recurring deposit", "🏦"),
    FD("Fixed deposit", "🔒"),
    STOCKS("Stocks", "📊"),
    PPF("PPF", "🛡️"),
    NPS("NPS", "👴"),
    EPF("EPF", "🏢"),
    GOLD("Gold", "🪙"),
    OTHER("Other", "💼");

    public final String label;
    public final String emoji;

    HoldingType(String label, String emoji) {
        this.label = label;
        this.emoji = emoji;
    }

    /** Deposit-style holdings whose value can be estimated from an interest rate. */
    public boolean hasInterest() {
        return this == RD || this == FD || this == PPF;
    }
}
