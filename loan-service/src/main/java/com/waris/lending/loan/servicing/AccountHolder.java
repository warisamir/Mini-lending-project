package com.waris.lending.loan.servicing;

import java.math.BigDecimal;

import com.waris.lending.loan.offer.RepaymentPlan.Instalment;
import lombok.RequiredArgsConstructor;

/** A party of a loan. The lender and the originator together receive exactly what the borrower pays. */
@RequiredArgsConstructor
enum AccountHolder {
    BORROWER("BOR"),
    LENDER("LEN"),
    /** Whoever brought the loan. Our own business does both and lends all the money, so nothing is due here yet. */
    ORIGINATOR("ORG");

    private final String prefix;

    String accountId(long number) {
        return "%s-%08d".formatted(prefix, number);
    }

    Instalment share(Instalment whole) {
        return this == ORIGINATOR ? new Instalment(whole.number(), BigDecimal.ZERO, BigDecimal.ZERO) : whole;
    }

}
