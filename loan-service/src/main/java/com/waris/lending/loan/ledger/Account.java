package com.waris.lending.loan.ledger;

public enum Account {
    /** Asset: principal the borrower still owes. */
    LOAN_PRINCIPAL,
    /** Asset: interest earned but not yet paid. */
    INTEREST_RECEIVABLE,
    /** Asset: the lender's bank account. */
    BANK,
    FEE_INCOME,
    /** Liability: tax collected on fees. */
    TAX_PAYABLE,
    INTEREST_INCOME
}
