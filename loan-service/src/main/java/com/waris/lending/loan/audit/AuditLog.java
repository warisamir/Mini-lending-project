package com.waris.lending.loan.audit;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.CorrelationIdFilter;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class AuditLog {

    private final AuditEventRepository events;
    private final Clock clock;

    /** Joins the caller's transaction, so a change and its audit row are saved together or not at all. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID applicationId, Actor actor, AuditAction action, Enum<?> from, Enum<?> to) {
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        events.save(new AuditEvent(applicationId, actor.id(), action, from == null ? null : from.name(), to.name(),
                correlationId == null ? "none" : correlationId, clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> history(UUID applicationId) {
        return events.findByApplicationIdOrderById(applicationId);
    }

}
