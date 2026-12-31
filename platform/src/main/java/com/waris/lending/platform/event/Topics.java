package com.waris.lending.platform.event;

public final class Topics {

    public static final String PAYOUT_REQUESTED = "lending.payout-requested";
    public static final String PAYMENT_SETTLED = "lending.payment-settled";
    public static final String LOAN_DISBURSED = "lending.loan-disbursed";
    /** Events that still fail after every retry wait here for a person. */
    static final String DEAD_LETTER_SUFFIX = ".dead-letter";

    private Topics() {
    }

}
