package com.waris.lending.loan.servicing;

import java.time.LocalDate;
import java.util.List;

import com.waris.lending.loan.offer.RepaymentPlan.Instalment;

/** One party's account in a loan, with its repayment schedule. */
record LoanAccount(String id, AccountHolder holder, List<Due> schedule) {

    record Due(LocalDate on, Instalment instalment) {
    }

}
