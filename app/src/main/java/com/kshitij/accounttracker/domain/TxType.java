package com.kshitij.accounttracker.domain;

/**
 * Kinds of ledger entries. Amounts are always positive except for ADJUST, which is signed.
 * Stored by name: new constants can be added freely (v0.2 added the LEND and HOLD families).
 *
 * <pre>
 * LEND          (account, fund)  →  a loan to a person          (your money goes out)
 * LEND_RETURN   loan             →  (account, fund)             (repayment, incl. interest)
 * HOLD_IN       outside          →  (account, HELD) for person  (you received their money)
 * HOLD_OUT      (account, HELD)  →  outside, for person         (given back / spent for them)
 * HOLD_MARK     (account, fund)  →  (account, HELD) for person  (part of your balance is theirs)
 * HOLD_RELEASE  (account, HELD)  →  (account, fund)             (their money becomes yours)
 * </pre>
 */
public enum TxType {
    EXPENSE("Expense"),
    INCOME("Income"),
    TRANSFER("Transfer"),
    INVEST("Invest"),
    REDEEM("Withdraw"),
    ADJUST("Adjustment"),
    LEND("Lent"),
    LEND_RETURN("Repayment received"),
    HOLD_IN("Received for someone"),
    HOLD_OUT("Paid out for someone"),
    HOLD_MARK("Marked as someone's money"),
    HOLD_RELEASE("Released to your money");

    public final String label;

    TxType(String label) {
        this.label = label;
    }

    public boolean isLending() {
        return this == LEND || this == LEND_RETURN;
    }

    public boolean isHolding() {
        return this == HOLD_IN || this == HOLD_OUT || this == HOLD_MARK || this == HOLD_RELEASE;
    }

    /** Signed effect on the grand total of all accounts (transfers between your funds net to 0). */
    public long totalEffect(long amount) {
        switch (this) {
            case INCOME:
            case REDEEM:
            case ADJUST:
            case LEND_RETURN:
            case HOLD_IN:
                return amount;
            case EXPENSE:
            case INVEST:
            case LEND:
            case HOLD_OUT:
                return -amount;
            default:
                return 0;
        }
    }
}
