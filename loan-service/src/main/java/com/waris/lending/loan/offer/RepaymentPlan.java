package com.waris.lending.loan.offer;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Equal monthly instalments on a reducing balance. Each amount is rounded to the paisa, and the last instalment takes
 * the rounding difference, so the principal parts always add up to exactly the amount lent.
 */
public record RepaymentPlan(List<Instalment> instalments) {

    static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal MONTHS_TIMES_PERCENT = BigDecimal.valueOf(1200);
    /** Far above any price allowed here. */
    private static final BigDecimal HIGHEST_MONTHLY_RATE = BigDecimal.ONE;
    private static final int APR_STEPS = 60;

    public record Instalment(int number, BigDecimal principal, BigDecimal interest) {

        public BigDecimal total() {
            return principal.add(interest);
        }

    }

    public static RepaymentPlan of(BigDecimal principal, BigDecimal annualRate, int months) {
        BigDecimal monthlyRate = annualRate.divide(MONTHS_TIMES_PERCENT, PRECISION);
        BigDecimal instalment = money(principal.multiply(monthlyRate, PRECISION)
                .divide(BigDecimal.ONE.subtract(discount(monthlyRate, months)), PRECISION));
        List<Instalment> plan = new ArrayList<>();
        BigDecimal balance = money(principal);
        for (int number = 1; number <= months; number++) {
            BigDecimal interest = money(balance.multiply(monthlyRate, PRECISION));
            BigDecimal part = number == months ? balance : instalment.subtract(interest);
            plan.add(new Instalment(number, part, interest));
            balance = balance.subtract(part);
        }
        return new RepaymentPlan(List.copyOf(plan));
    }

    public BigDecimal totalInterest() {
        return instalments.stream().map(Instalment::interest).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** How a total amount paid divides up. Each instalment takes interest first, then principal, oldest first. */
    public record Split(BigDecimal interest, BigDecimal principal, BigDecimal excess) {
    }

    public Split split(BigDecimal totalPaid) {
        BigDecimal interest = BigDecimal.ZERO;
        BigDecimal principal = BigDecimal.ZERO;
        for (Received received : receive(totalPaid)) {
            interest = interest.add(received.interest());
            principal = principal.add(received.principal());
        }
        return new Split(interest, principal, totalPaid.subtract(interest).subtract(principal));
    }

    /** What has been paid towards one instalment. */
    public record Received(Instalment instalment, BigDecimal interest, BigDecimal principal) {

        public BigDecimal total() {
            return interest.add(principal);
        }

        /** An instalment counts as paid only when it is covered in full. */
        public boolean isPaid() {
            return total().compareTo(instalment.total()) == 0;
        }

    }

    /** The same division as {@link #split}, for each instalment. */
    public List<Received> receive(BigDecimal totalPaid) {
        BigDecimal left = totalPaid;
        List<Received> received = new ArrayList<>();
        for (Instalment instalment : instalments) {
            BigDecimal toInterest = left.min(instalment.interest());
            BigDecimal toPrincipal = left.subtract(toInterest).min(instalment.principal());
            received.add(new Received(instalment, toInterest, toPrincipal));
            left = left.subtract(toInterest).subtract(toPrincipal);
        }
        return received;
    }

    /**
     * Annual percentage rate as RBI's Key Fact Statement illustration defines it: twelve times the monthly rate at
     * which the instalments are worth exactly what the borrower received after charges.
     */
    public BigDecimal apr(BigDecimal netDisbursed) {
        BigDecimal low = BigDecimal.ZERO;
        BigDecimal high = HIGHEST_MONTHLY_RATE;
        for (int step = 0; step < APR_STEPS; step++) {
            BigDecimal middle = low.add(high).divide(BigDecimal.valueOf(2), PRECISION);
            if (presentValue(middle).compareTo(netDisbursed) > 0) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low.multiply(MONTHS_TIMES_PERCENT).setScale(2, RoundingMode.HALF_EVEN);
    }

    static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_EVEN);
    }

    private BigDecimal presentValue(BigDecimal monthlyRate) {
        BigDecimal value = BigDecimal.ZERO;
        for (Instalment instalment : instalments) {
            value = value.add(instalment.total().multiply(discount(monthlyRate, instalment.number()), PRECISION));
        }
        return value;
    }

    private static BigDecimal discount(BigDecimal monthlyRate, int months) {
        return BigDecimal.ONE.divide(BigDecimal.ONE.add(monthlyRate).pow(months, PRECISION), PRECISION);
    }

}
