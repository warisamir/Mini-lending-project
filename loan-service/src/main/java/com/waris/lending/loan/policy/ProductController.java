package com.waris.lending.loan.policy;

import java.math.BigDecimal;

import com.waris.lending.loan.shared.AsText;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The product on offer now. It is read only: the numbers change with a reviewed release, never from a screen. */
@RestController
@RequiredArgsConstructor
class ProductController {

    private final LendingPolicy policy;

    record ProductView(String name, String version, String currency, @AsText BigDecimal minAmount,
            @AsText BigDecimal maxAmount, int minTenorMonths, int maxTenorMonths, @AsText BigDecimal annualRate,
            @AsText BigDecimal processingFeePercent, @AsText BigDecimal feeTaxPercent, int minMonthsInBusiness,
            @AsText BigDecimal minAnnualTurnover, @AsText BigDecimal maxPercentOfTurnover, int coolingOffDays,
            int offerValidDays) {
    }

    @GetMapping("/api/v1/product")
    ProductView product() {
        return new ProductView(policy.productName(), policy.version(), "INR", policy.minAmount(), policy.maxAmount(),
                policy.minTenorMonths(), policy.maxTenorMonths(), policy.annualRate(), policy.processingFeePercent(),
                policy.feeTaxPercent(), policy.minMonthsInBusiness(), policy.minAnnualTurnover(),
                policy.maxPercentOfTurnover(), policy.coolingOffDays(), policy.offerValidDays());
    }

}
