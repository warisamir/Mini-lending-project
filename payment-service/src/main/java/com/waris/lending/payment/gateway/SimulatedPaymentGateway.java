package com.waris.lending.payment.gateway;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.waris.lending.platform.event.PaymentKind;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Approves everything and moves no money. For development only. */
@Component
@ConditionalOnProperty(name = "payment.gateway.mode", havingValue = "simulated")
class SimulatedPaymentGateway implements PaymentGateway {

    private final Map<UUID, Outcome> outcomes = new ConcurrentHashMap<>();

    @Override
    public Outcome send(UUID reference, PaymentKind kind, BigDecimal amount) {
        return outcomes.computeIfAbsent(reference, id -> Outcome.SUCCEEDED);
    }

    @Override
    public Optional<Outcome> find(UUID reference) {
        return Optional.ofNullable(outcomes.get(reference));
    }

}
