package com.waris.lending.loan.policy;

import java.math.BigDecimal;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** The product's limits and prices. Percentages are written as 18.00 for 18%. */
@Validated
@ConfigurationProperties("lending.policy")
public record LendingPolicy(
        @NotBlank String version,
        @NotBlank String productName,
        @NotNull @Positive BigDecimal minAmount,
        @NotNull @Positive BigDecimal maxAmount,
        @Min(1) int minTenorMonths,
        @Min(1) int maxTenorMonths,
        @Min(0) int minMonthsInBusiness,
        @NotNull @PositiveOrZero BigDecimal minAnnualTurnover,
        @NotNull @Positive BigDecimal maxPercentOfTurnover,
        @NotNull @Positive BigDecimal annualRate,
        @NotNull @PositiveOrZero BigDecimal processingFeePercent,
        @NotNull @PositiveOrZero BigDecimal feeTaxPercent,
        @Min(1) int coolingOffDays,
        @Min(1) int offerValidDays,
        @NotBlank String grievanceContact) {
}
