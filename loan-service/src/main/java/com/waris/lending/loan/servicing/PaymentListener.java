package com.waris.lending.loan.servicing;

import com.waris.lending.platform.event.EventJson;
import com.waris.lending.platform.event.PaymentSettled;
import com.waris.lending.platform.event.Topics;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@Profile("!migrate")
@RequiredArgsConstructor
class PaymentListener {

    private final LoanService service;
    private final EventJson json;

    @KafkaListener(topics = Topics.PAYMENT_SETTLED)
    void onPaymentSettled(String event) {
        service.settle(json.read(event, PaymentSettled.class));
    }

}
