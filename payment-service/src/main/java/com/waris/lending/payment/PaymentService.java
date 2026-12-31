package com.waris.lending.payment;

import java.math.BigDecimal;
import java.util.UUID;

import com.waris.lending.platform.event.PaymentKind;
import com.waris.lending.platform.event.PayoutRequested;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
class PaymentService {

    private final PaymentStore payments;
    private final PaymentProcessor processor;
    private final TransactionTemplate transaction;

    record Repayment(Payment payment, boolean created) {
    }

    /** Safe to call again with the same request. */
    void payOut(PayoutRequested request) {
        UUID id = request.paymentId();
        transaction.executeWithoutResult(status -> {
            payments.addLoanAccount(request.loanId(), request.borrowerId());
            payments.add(id, PaymentKind.PAYOUT, request.loanId(), request.borrowerId(), id.toString(),
                    request.amount());
        });
        Payment payment = payments.find(id).filter(saved -> saved.kind() == PaymentKind.PAYOUT)
                .filter(saved -> saved.isSameRequest(request.loanId(), request.amount()))
                .orElseThrow(() -> new IllegalStateException(
                        "Payout " + id + " conflicts with an earlier payout of loan " + request.loanId()));
        processor.process(payment);
    }

    /** The same key returns the first payment again. The same key with other details is refused (D-007). */
    Repayment repay(Actor actor, UUID loanId, BigDecimal amount, String key) {
        actor.require(Role.APPLICANT);
        if (!payments.isPaidOut(loanId, actor.id())) {
            throw DomainException.notFound("You have no active loan with this id");
        }
        boolean created = payments.add(UUID.randomUUID(), PaymentKind.REPAYMENT, loanId, actor.id(), key, amount);
        Payment payment = payments.findByKey(PaymentKind.REPAYMENT, actor.id(), key).orElseThrow();
        if (!payment.isSameRequest(loanId, amount)) {
            throw DomainException.conflict("This Idempotency-Key was used for a different payment");
        }
        processor.process(payment);
        return new Repayment(payments.find(payment.id()).orElseThrow(), created);
    }

    Payment get(Actor actor, UUID id) {
        return payments.find(id).filter(payment -> actor.isStaff() || payment.borrowerId().equals(actor.id()))
                .orElseThrow(() -> DomainException.notFound("Payment not found"));
    }

}
