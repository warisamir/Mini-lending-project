package com.waris.lending.payment;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.waris.lending.payment.gateway.PaymentGateway;
import com.waris.lending.payment.gateway.PaymentGateway.Outcome;
import com.waris.lending.platform.event.Outbox;
import com.waris.lending.platform.event.PaymentSettled;
import com.waris.lending.platform.event.Topics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Takes a saved payment to its final status. The provider is never called inside a database transaction (D-008). */
@Slf4j
@Component
class PaymentProcessor {

    private static final int BATCH = 100;

    private final PaymentStore payments;
    private final PaymentGateway gateway;
    private final Outbox outbox;
    private final TransactionTemplate transaction;
    private final Duration staleAfter;

    PaymentProcessor(PaymentStore payments, PaymentGateway gateway, Outbox outbox, TransactionTemplate transaction,
            @Value("${payment.recovery.stale-after}") Duration staleAfter) {
        this.payments = payments;
        this.gateway = gateway;
        this.outbox = outbox;
        this.transaction = transaction;
        this.staleAfter = staleAfter;
    }

    /** Does nothing if the payment is already being processed or finished. */
    void process(Payment payment) {
        if (payments.move(payment.id(), PaymentStatus.CREATED, PaymentStatus.PROCESSING, null)) {
            record(payment, PaymentStatus.PROCESSING, send(payment));
        }
    }

    /** Finishes payments that a crash, a timeout or a slow provider left open. Safe to run on several instances. */
    void recover() {
        forEach(payments.unfinished(PaymentStatus.CREATED, staleAfter, BATCH), this::process);
        forEach(payments.unfinished(PaymentStatus.PROCESSING, staleAfter, BATCH),
                payment -> payments.move(payment.id(), PaymentStatus.PROCESSING, PaymentStatus.PENDING, null));
        forEach(payments.unfinished(PaymentStatus.PENDING, Duration.ZERO, BATCH), payment -> {
            payments.markChecked(payment.id());
            // If the provider never got it, sending again is safe because the reference stays the same.
            Outcome outcome = gateway.find(payment.id()).orElseGet(() -> send(payment));
            record(payment, PaymentStatus.PENDING, outcome);
        });
    }

    private Outcome send(Payment payment) {
        try {
            return gateway.send(payment.id(), payment.kind(), payment.amount());
        } catch (RuntimeException ex) {
            log.warn("Payment {} has an unknown outcome: {}", payment.id(), ex.getClass().getSimpleName());
            return Outcome.PENDING;
        }
    }

    private void record(Payment payment, PaymentStatus from, Outcome outcome) {
        PaymentStatus to = switch (outcome) {
            case SUCCEEDED -> PaymentStatus.SUCCEEDED;
            case DECLINED -> PaymentStatus.FAILED;
            case PENDING -> PaymentStatus.PENDING;
        };
        if (from == to) {
            return;
        }
        transaction.executeWithoutResult(status -> {
            String reason = to == PaymentStatus.FAILED ? "Declined by the provider" : null;
            if (payments.move(payment.id(), from, to, reason) && to.isFinal()) {
                outbox.add(Topics.PAYMENT_SETTLED, payment.loanId(), new PaymentSettled(payment.id(),
                        payment.loanId(), payment.kind(), to == PaymentStatus.SUCCEEDED, payment.amount()));
            }
        });
    }

    private static void forEach(List<Payment> payments, Consumer<Payment> action) {
        for (Payment payment : payments) {
            try {
                action.accept(payment);
            } catch (RuntimeException ex) {
                UUID id = payment.id();
                log.error("Could not recover payment {}. The next run tries again", id, ex);
            }
        }
    }

}
