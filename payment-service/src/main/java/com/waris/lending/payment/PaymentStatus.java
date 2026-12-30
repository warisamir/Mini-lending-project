package com.waris.lending.payment;

import java.util.Set;

public enum PaymentStatus {
    CREATED,
    PROCESSING,
    /** The provider has not given a final answer. Never treated as failed: the money may have moved (D-009). */
    PENDING,
    SUCCEEDED,
    FAILED;

    boolean canMoveTo(PaymentStatus next) {
        return switch (this) {
            case CREATED -> next == PROCESSING;
            case PROCESSING -> Set.of(PENDING, SUCCEEDED, FAILED).contains(next);
            case PENDING -> next.isFinal();
            case SUCCEEDED, FAILED -> false;
        };
    }

    boolean isFinal() {
        return this == SUCCEEDED || this == FAILED;
    }

}
