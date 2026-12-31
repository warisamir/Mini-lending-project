package com.waris.lending.payment.gateway;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import com.waris.lending.platform.event.PaymentKind;

/**
 * The payment provider. An adapter must pass the reference on as the provider's own idempotency key, so sending the
 * same reference again never moves money again, and must time out well before {@code payment.recovery.stale-after}.
 */
public interface PaymentGateway {

    enum Outcome {
        SUCCEEDED,
        DECLINED,
        /** No final answer yet. */
        PENDING
    }

    Outcome send(UUID reference, PaymentKind kind, BigDecimal amount);

    /** Empty if the provider has never seen this reference. */
    Optional<Outcome> find(UUID reference);

}
