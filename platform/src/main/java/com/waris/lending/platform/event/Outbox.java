package com.waris.lending.platform.event;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Saves an event in the caller's transaction, so it is sent if, and only if, the change it reports is saved (D-013). */
@Component
@RequiredArgsConstructor
public class Outbox {

    private final JdbcClient jdbc;
    private final EventJson json;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void add(String topic, UUID loanId, Object event) {
        jdbc.sql("INSERT INTO outbox_event (topic, event_key, payload, created_at) VALUES (?, ?, ?, ?)")
                .params(topic, loanId.toString(), json.write(event), Timestamp.from(clock.instant())).update();
    }

}
