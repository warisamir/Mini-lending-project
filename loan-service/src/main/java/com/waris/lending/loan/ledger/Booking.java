package com.waris.lending.loan.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/** One ledger transaction as it was booked. {@code changes} holds debits minus credits for each account it touched. */
public record Booking(long id, String kind, String reference, Instant bookedAt, Map<Account, BigDecimal> changes) {

    public BigDecimal change(Account account) {
        return changes.getOrDefault(account, BigDecimal.ZERO);
    }

}
