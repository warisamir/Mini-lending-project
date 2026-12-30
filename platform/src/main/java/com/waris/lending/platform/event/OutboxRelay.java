package com.waris.lending.platform.event;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Sends saved events to Kafka. A crash can send an event twice but never lose one, so consumers must expect repeats. */
@Component
@Profile("!migrate")
@RequiredArgsConstructor
class OutboxRelay {

    private static final int BATCH = 100;
    private static final int SEND_TIMEOUT_SECONDS = 20;

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final Clock clock;

    private record Pending(long id, String topic, String eventKey, String payload) {
    }

    @Scheduled(fixedDelayString = "${lending.outbox.interval:500ms}")
    @Transactional
    public void sendPending() throws Exception {
        // One instance sends at a time, which keeps the events of a loan in order.
        if (!jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtext('outbox_event'))").query(Boolean.class).single()) {
            return;
        }
        List<Pending> events = jdbc.sql("""
                SELECT id, topic, event_key, payload FROM outbox_event
                WHERE sent_at IS NULL ORDER BY id LIMIT ?""").param(BATCH).query(Pending.class).list();
        if (events.isEmpty()) {
            return;
        }
        var sent = events.stream().map(event -> kafka.send(event.topic(), event.eventKey(), event.payload()))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(sent).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        jdbc.sql("UPDATE outbox_event SET sent_at = :now WHERE id IN (:ids)")
                .param("now", Timestamp.from(clock.instant()))
                .param("ids", events.stream().map(Pending::id).toList()).update();
    }

}
