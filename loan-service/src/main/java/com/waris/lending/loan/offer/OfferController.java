package com.waris.lending.loan.offer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.waris.lending.loan.policy.LendingPolicy;
import com.waris.lending.platform.web.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/applications/{id}/offer")
@RequiredArgsConstructor
class OfferController {

    private final OfferService service;
    private final LendingPolicy policy;

    record InstalmentView(int number, @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal principal,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal interest,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal total) {
    }

    /** The figures of the Key Fact Statement. */
    record KeyFacts(long offerId, String currency,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal loanAmount,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal processingFee,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal taxOnFee,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal netDisbursed,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal annualInterestRate,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal annualPercentageRate, int tenorMonths,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal instalment,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalInterest,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalRepayable, int coolingOffDays,
            String grievanceContact, String policyVersion, Instant createdAt, Instant expiresAt,
            List<InstalmentView> schedule) {

        static KeyFacts of(LoanOffer offer, String grievanceContact) {
            BigDecimal principal = RepaymentPlan.money(offer.getPrincipal());
            BigDecimal interest = RepaymentPlan.money(offer.getTotalInterest());
            return new KeyFacts(offer.getId(), "INR", principal, RepaymentPlan.money(offer.getProcessingFee()),
                    RepaymentPlan.money(offer.getFeeTax()), RepaymentPlan.money(offer.getNetDisbursed()),
                    RepaymentPlan.money(offer.getAnnualRate()), RepaymentPlan.money(offer.getApr()),
                    offer.getTenorMonths(), RepaymentPlan.money(offer.getInstalment()), interest,
                    principal.add(interest), offer.getCoolingOffDays(), grievanceContact,
                    offer.getPolicyVersion(), offer.getCreatedAt(), offer.getExpiresAt(),
                    offer.plan().instalments().stream().map(part -> new InstalmentView(part.number(),
                            part.principal(), part.interest(), part.total())).toList());
        }

    }

    @GetMapping
    KeyFacts keyFacts(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return KeyFacts.of(service.get(Actor.from(token), id), policy.grievanceContact());
    }

}
