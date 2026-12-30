package com.waris.lending.loan.offer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.waris.lending.loan.policy.LendingPolicy;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** The exact terms shown to the borrower. */
@Entity
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID applicationId;
    private String policyVersion;
    private BigDecimal principal;
    private BigDecimal annualRate;
    private int tenorMonths;
    private BigDecimal processingFee;
    private BigDecimal feeTax;
    private BigDecimal netDisbursed;
    private BigDecimal instalment;
    private BigDecimal totalInterest;
    private BigDecimal apr;
    private int coolingOffDays;
    private Instant createdAt;
    private Instant expiresAt;

    LoanOffer(UUID applicationId, BigDecimal principal, int tenorMonths, LendingPolicy policy, Instant now) {
        RepaymentPlan plan = RepaymentPlan.of(principal, policy.annualRate(), tenorMonths);
        this.applicationId = applicationId;
        this.policyVersion = policy.version();
        this.principal = RepaymentPlan.money(principal);
        this.annualRate = policy.annualRate();
        this.tenorMonths = tenorMonths;
        this.processingFee = percent(this.principal, policy.processingFeePercent());
        this.feeTax = percent(processingFee, policy.feeTaxPercent());
        this.netDisbursed = this.principal.subtract(processingFee).subtract(feeTax);
        this.instalment = plan.instalments().get(0).total();
        this.totalInterest = plan.totalInterest();
        this.apr = plan.apr(netDisbursed);
        this.coolingOffDays = policy.coolingOffDays();
        this.createdAt = now;
        this.expiresAt = now.plus(Duration.ofDays(policy.offerValidDays()));
    }

    public RepaymentPlan plan() {
        return RepaymentPlan.of(principal, annualRate, tenorMonths);
    }

    boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    private static BigDecimal percent(BigDecimal amount, BigDecimal percent) {
        return RepaymentPlan.money(amount.multiply(percent).movePointLeft(2));
    }

}
