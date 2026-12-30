package com.waris.lending.payment;

import com.waris.lending.platform.event.EventJson;
import com.waris.lending.platform.event.PayoutRequested;
import com.waris.lending.platform.event.Topics;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@Profile("!migrate")
@RequiredArgsConstructor
class PayoutListener {

    private final PaymentService service;
    private final EventJson json;

    @KafkaListener(topics = Topics.PAYOUT_REQUESTED)
    void onPayoutRequested(String event) {
        service.payOut(json.read(event, PayoutRequested.class));
    }

}
