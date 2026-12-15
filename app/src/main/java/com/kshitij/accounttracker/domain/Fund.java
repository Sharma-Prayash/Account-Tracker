package com.kshitij.accounttracker.domain;

/**
 * Every account's balance is split into these funds. The account total always equals the real
 * bank balance; funds only say what the money is for, and whose it is.
 *
 * <p>Stored by name, so adding a constant (v0.2 added HELD) never disturbs existing data. Keep new
 * constants at the end: the first three are the user-selectable ones in fund toggles.
 */
public enum Fund {
    MONTHLY("Monthly", "This cycle's salary and income. Expenses are paid from here by default."),
    SAVINGS("Savings", "Money kept aside. Expenses never touch it unless you choose it."),
    INVEST("Invest reserve", "Money kept in the account but earmarked for investing."),
    HELD("Others' money", "Money that sits in your account but belongs to someone else.");

    public final String label;
    public final String help;

    Fund(String label, String help) {
        this.label = label;
        this.help = help;
    }

    /** True for funds that are the user's own money (everything except HELD). */
    public boolean isMine() {
        return this != HELD;
    }
}
