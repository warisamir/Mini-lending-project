package com.waris.lending.loan.offer;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Random;

import com.waris.lending.loan.offer.RepaymentPlan.Instalment;
import com.waris.lending.loan.offer.RepaymentPlan.Received;
import org.junit.jupiter.api.Test;

class RepaymentPlanTest {

    /** RBI's Key Fact Statement illustration: 20,000 at 15% over 24 months, 400 in charges, APR 17.07%. */
    @Test
    void matchesTheRbiIllustration() {
        RepaymentPlan plan = RepaymentPlan.of(new BigDecimal("20000"), new BigDecimal("15"), 24);
        assertThat(plan.instalments().get(0).total()).isEqualByComparingTo("969.73");
        assertThat(plan.apr(new BigDecimal("19600"))).isEqualByComparingTo("17.07");
    }

    @Test
    void withoutChargesTheAprIsTheInterestRate() {
        RepaymentPlan plan = RepaymentPlan.of(new BigDecimal("500000"), new BigDecimal("18"), 12);
        assertThat(plan.apr(new BigDecimal("500000"))).isEqualByComparingTo("18.00");
    }

    @Test
    void everyPlanRepaysExactlyWhatWasLent() {
        Random random = new Random(20261230);
        for (int run = 0; run < 2_000; run++) {
            BigDecimal principal = BigDecimal.valueOf(5_000_000L + random.nextInt(95_000_000), 2);
            BigDecimal rate = BigDecimal.valueOf(100 + random.nextInt(3_500), 2);
            int months = 1 + random.nextInt(60);
            RepaymentPlan plan = RepaymentPlan.of(principal, rate, months);

            assertThat(plan.instalments()).hasSize(months)
                    .allSatisfy(part -> assertThat(part.principal()).isPositive())
                    .allSatisfy(part -> assertThat(part.interest()).isNotNegative());
            assertThat(plan.instalments().stream().map(Instalment::principal).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .as("%s at %s over %s", principal, rate, months).isEqualByComparingTo(principal);
            BigDecimal owed = principal.add(plan.totalInterest());
            BigDecimal paid = BigDecimal.valueOf(random.nextInt(2_000_000), 2).min(owed);
            var part = plan.split(paid);
            assertThat(part.interest().add(part.principal())).as("nothing is lost").isEqualByComparingTo(paid);
            assertThat(part.excess()).isZero();
            var received = plan.receive(paid);
            assertThat(received.stream().map(Received::total).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo(paid);
            assertThat(received.stream().filter(one -> !one.isPaid() && one.total().signum() > 0).count())
                    .as("at most one instalment is paid in part").isLessThanOrEqualTo(1);
            var all = plan.split(owed.add(BigDecimal.TEN));
            assertThat(all.principal()).isEqualByComparingTo(principal);
            assertThat(all.interest()).isEqualByComparingTo(plan.totalInterest());
            assertThat(all.excess()).isEqualByComparingTo(BigDecimal.TEN);
            BigDecimal usual = plan.instalments().get(0).total();
            BigDecimal last = plan.instalments().get(months - 1).total();
            assertThat(last.subtract(usual).abs()).as("last instalment").isLessThanOrEqualTo(BigDecimal.ONE);
        }
    }

}
