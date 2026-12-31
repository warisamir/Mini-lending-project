package com.waris.lending.loan.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.waris.lending.loan.policy.EligibilityRule.Request;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EligibilityRuleTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);
    private static final LendingPolicy POLICY = new LendingPolicy("test", "Test loan", new BigDecimal("50000"),
            new BigDecimal("1000000"), 3, 24, 24, new BigDecimal("1000000"), new BigDecimal("20"),
            new BigDecimal("18"), new BigDecimal("2"), new BigDecimal("18"), 3, 7, "test");

    /** Each limit is tested exactly on the line and just past it. */
    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
            "50000,       3, 2024-12-30, 1000000,    none",
            "49999.99,    3, 2024-12-30, 1000000,    AMOUNT_BELOW_MINIMUM",
            "1000000,    24, 2010-01-01, 5000000,    none",
            "1000000.01, 24, 2010-01-01, 9000000,    AMOUNT_ABOVE_MAXIMUM",
            "100000,      2, 2010-01-01, 9000000,    TENOR_OUT_OF_RANGE",
            "100000,     25, 2010-01-01, 9000000,    TENOR_OUT_OF_RANGE",
            "100000,     12, 2024-12-31, 9000000,    BUSINESS_TOO_NEW",
            "50000,      12, 2010-01-01, 999999.99,  TURNOVER_TOO_LOW",
            "200000,     12, 2010-01-01, 1000000,    none",
            "200000.01,  12, 2010-01-01, 1000000,    AMOUNT_TOO_HIGH_FOR_TURNOVER" })
    void checksEachLimit(BigDecimal amount, int months, LocalDate since, BigDecimal turnover, EligibilityRule broken) {
        var result = EligibilityRule.brokenBy(new Request(amount, months, since, turnover), POLICY, TODAY);
        if (broken == null) {
            assertThat(result).isEmpty();
        } else {
            assertThat(result).containsExactly(broken);
        }
    }

}
