package com.waris.lending.payment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.waris.lending.platform.event.PaymentKind;
import com.waris.lending.platform.web.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
class PaymentController {

    private final PaymentService service;

    record RepaymentRequest(@NotNull UUID loanId,
            @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal amount) {
    }

    record PaymentView(UUID id, PaymentKind kind, UUID loanId, String currency,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount, PaymentStatus status, Instant createdAt) {

        static PaymentView of(Payment payment) {
            return new PaymentView(payment.id(), payment.kind(), payment.loanId(), "INR",
                    payment.amount().setScale(2, RoundingMode.UNNECESSARY), payment.status(), payment.createdAt());
        }

    }

    /** 201 for a new payment, 200 when the key repeats an earlier one. */
    @PostMapping
    ResponseEntity<PaymentView> repay(@AuthenticationPrincipal Jwt token,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[A-Za-z0-9-]{16,64}") String key,
            @Valid @RequestBody RepaymentRequest request) {
        var result = service.repay(Actor.from(token), request.loanId(), request.amount(), key);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(PaymentView.of(result.payment()));
    }

    @GetMapping("/{id}")
    PaymentView get(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return PaymentView.of(service.get(Actor.from(token), id));
    }

}
