package com.waris.lending.platform.event;

import java.math.BigDecimal;
import java.util.UUID;

/** The final result of a payment. May arrive more than once: use the payment id to recognise a repeat. */
public record PaymentSettled(UUID paymentId, UUID loanId, PaymentKind kind, boolean succeeded, BigDecimal amount) {
}
