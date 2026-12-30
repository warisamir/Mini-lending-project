package com.waris.lending.payment;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("!migrate")
@RequiredArgsConstructor
class RecoveryJob {

    private final PaymentProcessor processor;

    @Scheduled(initialDelayString = "${payment.recovery.interval}", fixedDelayString = "${payment.recovery.interval}")
    void run() {
        processor.recover();
    }

}
