package com.waris.lending.loan.servicing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.waris.lending.loan.offer.RepaymentPlan.Instalment;
import com.waris.lending.loan.servicing.LoanService.Statement;
import com.waris.lending.platform.web.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class LoanController {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final LoanService service;
    private final Clock clock;

    record AcceptRequest(@NotNull Long offerId,
            @AssertTrue(message = "must be true: read the key facts first") boolean keyFactsRead) {
    }

    record LoanView(UUID id, LoanStatus status, Instant acceptedAt) {

        static LoanView of(Loan loan) {
            return new LoanView(loan.getId(), loan.getStatus(), loan.getAcceptedAt());
        }

    }

    record DueView(int number, LocalDate dueOn, @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
            boolean paid) {
    }

    record StatementView(UUID id, LoanStatus status, String currency,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal principalOutstanding,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalPaid, long daysPastDue,
            List<DueView> instalments) {

        /** An instalment counts as paid only when it is covered in full. */
        static StatementView of(Statement statement, LocalDate today) {
            Loan loan = statement.loan();
            List<DueView> dues = new ArrayList<>();
            long daysPastDue = 0;
            if (loan.getDisbursedAt() != null) {
                LocalDate start = LocalDate.ofInstant(loan.getDisbursedAt(), INDIA);
                BigDecimal needed = BigDecimal.ZERO;
                for (Instalment instalment : statement.offer().plan().instalments()) {
                    needed = needed.add(instalment.total());
                    boolean paid = needed.compareTo(statement.totalPaid()) <= 0;
                    LocalDate dueOn = start.plusMonths(instalment.number());
                    dues.add(new DueView(instalment.number(), dueOn, instalment.total(), paid));
                    if (!paid && daysPastDue == 0 && dueOn.isBefore(today)) {
                        daysPastDue = ChronoUnit.DAYS.between(dueOn, today);
                    }
                }
            }
            return new StatementView(loan.getId(), loan.getStatus(), "INR", rupees(statement.principalOutstanding()),
                    rupees(statement.totalPaid()), daysPastDue, dues);
        }

        private static BigDecimal rupees(BigDecimal amount) {
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        }

    }

    @PostMapping("/applications/{id}/offer/accept")
    @ResponseStatus(HttpStatus.CREATED)
    LoanView accept(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
            @Valid @RequestBody AcceptRequest request) {
        return LoanView.of(service.accept(Actor.from(token), id, request.offerId()));
    }

    @GetMapping("/applications/{id}/loan")
    LoanView ofApplication(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return LoanView.of(service.ofApplication(Actor.from(token), id));
    }

    @GetMapping("/loans/{id}")
    StatementView statement(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return StatementView.of(service.statement(Actor.from(token), id), LocalDate.now(clock.withZone(INDIA)));
    }

    @PostMapping("/loans/{id}/retry-disbursement")
    LoanView retryDisbursement(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return LoanView.of(service.retryDisbursement(Actor.from(token), id));
    }

}
