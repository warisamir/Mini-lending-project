package com.waris.lending.loan.application;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** What the applicant fills in. Amounts are in INR. Product limits are applied by the eligibility rules, not here. */
public record ApplicationDetails(
        @NotBlank @Size(max = 200) String businessName,
        @NotNull BusinessType businessType,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal requestedAmount,
        @NotNull @Min(1) @Max(60) Integer tenorMonths,
        @NotBlank @Size(max = 500) String purpose,
        @NotNull @PastOrPresent LocalDate operatingSince,
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal annualTurnover) {
}
