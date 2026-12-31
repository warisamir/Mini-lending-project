package com.waris.lending.loan.servicing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import com.waris.lending.loan.offer.LoanOffer;
import com.waris.lending.loan.offer.RepaymentPlan.Received;

/** The repayment plan of a paid-out loan with its due dates and what has arrived. Empty before the payout. */
record LoanSchedule(List<Row> rows) {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    /** {@code balanceAfter} is the principal left once this and all earlier instalments are paid. */
    record Row(LocalDate dueOn, Received received, BigDecimal balanceAfter) {

        boolean isLate(LocalDate today) {
            return !received.isPaid() && dueOn.isBefore(today);
        }

    }

    static LoanSchedule of(Loan loan, LoanOffer offer, BigDecimal totalPaid) {
        if (loan.getDisbursedAt() == null) {
            return new LoanSchedule(List.of());
        }
        LocalDate start = LocalDate.ofInstant(loan.getDisbursedAt(), INDIA);
        BigDecimal balance = offer.getPrincipal();
        List<Row> rows = new ArrayList<>();
        for (Received received : offer.plan().receive(totalPaid)) {
            balance = balance.subtract(received.instalment().principal());
            rows.add(new Row(start.plusMonths(received.instalment().number()), received, balance));
        }
        return new LoanSchedule(List.copyOf(rows));
    }

    /** Counted from the oldest instalment that is not paid in full. */
    long daysPastDue(LocalDate today) {
        return rows.stream().filter(row -> row.isLate(today)).findFirst()
                .map(row -> ChronoUnit.DAYS.between(row.dueOn(), today)).orElse(0L);
    }

}
