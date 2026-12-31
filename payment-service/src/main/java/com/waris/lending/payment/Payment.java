package com.waris.lending.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.waris.lending.platform.event.PaymentKind;

public record Payment(UUID id, PaymentKind kind, UUID loanId, String borrowerId, String idempotencyKey,
        BigDecimal amount, PaymentStatus status, Instant createdAt) {

    boolean isSameRequest(UUID otherLoanId, BigDecimal otherAmount) {
        return loanId.equals(otherLoanId) && amount.compareTo(otherAmount) == 0;
    }

}
