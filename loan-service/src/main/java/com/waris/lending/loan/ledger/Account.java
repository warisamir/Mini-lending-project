package com.waris.lending.loan.ledger;

public enum Account {
    /** Asset: principal the borrower still owes. */
    LOAN_PRINCIPAL,
    /** Asset: the lender's bank account. */
    BANK,
    /** Liability: money the borrower paid beyond what they owed. */
    REFUND_PAYABLE,
    FEE_INCOME,
    /** Liability: tax collected on fees. */
    TAX_PAYABLE,
    /** Booked when the borrower pays it. */
    INTEREST_INCOME
}
