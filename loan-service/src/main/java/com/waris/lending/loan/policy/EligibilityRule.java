package com.waris.lending.loan.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/** Every rule is checked each time, so the analyst sees all the reasons at once. */
public enum EligibilityRule {
    AMOUNT_BELOW_MINIMUM {
        @Override
        boolean broken(Request request, LendingPolicy policy, LocalDate today) {
            return request.amount().compareTo(policy.minAmount()) < 0;
        }
    },
    AMOUNT_ABOVE_MAXIMUM {
        @Override
        boolean broken(Request request, LendingPolicy policy, LocalDate today) {
            return request.amount().compareTo(policy.maxAmount()) > 0;
        }
    },
    TENOR_OUT_OF_RANGE {
        @Override
        boolean broken(Request request, LendingPolicy policy, LocalDate today) {
            return request.tenorMonths() < policy.minTenorMonths() || request.tenorMonths() > policy.maxTenorMonths();
        }
    },
    BUSINESS_TOO_NEW {
        @Override
        boolean broken(Request request, LendingPolicy policy, LocalDate today) {
            return request.operatingSince().isAfter(today.minusMonths(policy.minMonthsInBusiness()));
        }
    },
    TURNOVER_TOO_LOW {
        @Override
        boolean broken(Request request, LendingPolicy policy, LocalDate today) {
            return request.annualTurnover().compareTo(policy.minAnnualTurnover()) < 0;
        }
    },
    AMOUNT_TOO_HIGH_FOR_TURNOVER {
        @Override
        boolean broken(Request request, LendingPolicy policy, LocalDate today) {
            BigDecimal limit = request.annualTurnover().multiply(policy.maxPercentOfTurnover()).movePointLeft(2);
            return request.amount().compareTo(limit) > 0;
        }
    };

    public record Request(BigDecimal amount, int tenorMonths, LocalDate operatingSince, BigDecimal annualTurnover) {
    }

    abstract boolean broken(Request request, LendingPolicy policy, LocalDate today);

    static List<EligibilityRule> brokenBy(Request request, LendingPolicy policy, LocalDate today) {
        return Arrays.stream(values()).filter(rule -> rule.broken(request, policy, today)).toList();
    }
}
