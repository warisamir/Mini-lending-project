package com.waris.lending.platform.event;

import java.math.BigDecimal;
import java.util.UUID;

/** Loan service asks for one payout. The id becomes the payment's id, so a repeated event cannot pay twice. */
public record PayoutRequested(UUID paymentId, UUID loanId, String borrowerId, BigDecimal amount) {
}
