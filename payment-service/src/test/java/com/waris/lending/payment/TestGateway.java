package com.waris.lending.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.waris.lending.payment.gateway.PaymentGateway;
import com.waris.lending.platform.event.PaymentKind;
import org.springframework.boot.test.context.TestComponent;

/** A provider that remembers every call. Unlike a real one, it does not hide repeats, so the tests can count them. */
@TestComponent
class TestGateway implements PaymentGateway {

    final List<UUID> sent = new CopyOnWriteArrayList<>();
    final Map<UUID, Outcome> known = new ConcurrentHashMap<>();
    volatile Function<UUID, Outcome> answer = id -> Outcome.SUCCEEDED;

    @Override
    public Outcome send(UUID reference, PaymentKind kind, BigDecimal amount) {
        sent.add(reference);
        return answer.apply(reference);
    }

    @Override
    public Optional<Outcome> find(UUID reference) {
        return Optional.ofNullable(known.get(reference));
    }

    long timesSent(UUID reference) {
        return sent.stream().filter(reference::equals).count();
    }

}
