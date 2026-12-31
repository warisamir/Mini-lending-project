package com.waris.lending.loan.servicing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import com.waris.lending.loan.offer.RepaymentPlan;
import com.waris.lending.loan.offer.RepaymentPlan.Instalment;
import com.waris.lending.loan.offer.RepaymentPlan.Received;
import com.waris.lending.loan.servicing.LoanAccount.Due;

/** The stored schedule of an account with what has arrived. Empty until the schedule is made. */
record LoanSchedule(List<Row> rows) {

    /** {@code balanceAfter} is the principal left once this and all earlier instalments are paid. */
    record Row(LocalDate dueOn, Received received, BigDecimal balanceAfter) {

        boolean isLate(LocalDate today) {
            return !received.isPaid() && dueOn.isBefore(today);
        }

    }

    static LoanSchedule of(LoanAccount account, BigDecimal totalPaid) {
        if (account == null) {
            return new LoanSchedule(List.of());
        }
        List<Due> dues = account.schedule();
        var plan = new RepaymentPlan(dues.stream().map(Due::instalment).toList());
        BigDecimal balance = plan.instalments().stream().map(Instalment::principal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Received> received = plan.receive(totalPaid);
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < dues.size(); i++) {
            balance = balance.subtract(dues.get(i).instalment().principal());
            rows.add(new Row(dues.get(i).on(), received.get(i), balance));
        }
        return new LoanSchedule(List.copyOf(rows));
    }

    /** Counted from the oldest instalment that is not paid in full. */
    long daysPastDue(LocalDate today) {
        return rows.stream().filter(row -> row.isLate(today)).findFirst()
                .map(row -> ChronoUnit.DAYS.between(row.dueOn(), today)).orElse(0L);
    }

}
