package com.waris.lending.loan.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.springframework.data.domain.Page;

/** Amounts are sent as text, so clients do not lose precision. */
public record ApplicationView(UUID id, String businessName, BusinessType businessType,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal requestedAmount, String currency, int tenorMonths,
        String purpose, LocalDate operatingSince,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal annualTurnover, ApplicationStatus status, long version, Instant createdAt, Instant updatedAt) {

    public record ViewPage(List<ApplicationView> items, int page, int size, long total) {

        static ViewPage of(Page<LoanApplication> page) {
            return new ViewPage(page.map(ApplicationView::of).getContent(), page.getNumber(), page.getSize(),
                    page.getTotalElements());
        }

    }

    public static ApplicationView of(LoanApplication application) {
        return new ApplicationView(application.getId(), application.getBusinessName(), application.getBusinessType(),
                application.getRequestedAmount().setScale(2, RoundingMode.UNNECESSARY), "INR",
                application.getTenorMonths(), application.getPurpose(), application.getOperatingSince(),
                application.getAnnualTurnover().setScale(2, RoundingMode.UNNECESSARY), application.getStatus(),
                application.getVersion(), application.getCreatedAt(), application.getUpdatedAt());
    }

}
