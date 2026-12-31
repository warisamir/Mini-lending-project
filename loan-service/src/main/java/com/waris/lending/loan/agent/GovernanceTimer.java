package com.waris.lending.loan.agent;

import java.time.Clock;
import java.time.Duration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Makes one report a day. It looks every hour, so a day on which the computer was off is made up for. */
@Slf4j
@Component
@Profile("!job")
@RequiredArgsConstructor
class GovernanceTimer {

    private static final String SELF = "system:governance";
    private static final Duration EVERY = Duration.ofDays(1);

    private final GovernanceCheck check;
    private final GovernanceStore store;
    private final Clock clock;

    @Scheduled(initialDelayString = "2m", fixedDelayString = "1h")
    void runIfDue() {
        if (store.latest().filter(last -> last.periodEnd().isAfter(clock.instant().minus(EVERY))).isPresent()) {
            return;
        }
        GovernanceReport report = check.run(SELF);
        if (report.findings().isEmpty()) {
            log.info("Governance report {}: no findings in {} runs", report.id(), report.runs());
        } else {
            log.warn("Governance report {}: {} findings need the AI owner", report.id(), report.findings().size());
        }
    }

}
