package com.waris.lending.loan.ledger;

import java.math.BigDecimal;

/** One side of a ledger transaction. */
public record Posting(Account account, BigDecimal debit, BigDecimal credit) {

    public static Posting debit(Account account, BigDecimal amount) {
        return new Posting(account, amount, BigDecimal.ZERO);
    }

    public static Posting credit(Account account, BigDecimal amount) {
        return new Posting(account, BigDecimal.ZERO, amount);
    }

    boolean isZero() {
        return debit.signum() == 0 && credit.signum() == 0;
    }

}
