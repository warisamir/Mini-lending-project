package com.waris.lending.loan.servicing;

import com.waris.lending.platform.event.EventJson;
import com.waris.lending.platform.event.LoanDisbursed;
import com.waris.lending.platform.event.Topics;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Makes the repayment schedules after the payout, so a problem here can never undo or repeat a payout. */
@Component
@Profile("!job")
@RequiredArgsConstructor
class DisbursementListener {

    private final LoanService service;
    private final EventJson json;

    @KafkaListener(topics = Topics.LOAN_DISBURSED)
    void onLoanDisbursed(String event) {
        service.openAccounts(json.read(event, LoanDisbursed.class).loanId());
    }

}
