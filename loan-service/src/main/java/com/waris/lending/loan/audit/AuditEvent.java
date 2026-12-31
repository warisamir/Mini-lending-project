package com.waris.lending.loan.audit;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** Who did what, and when. Holds ids and statuses only, never business details. */
@Entity
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID applicationId;
    private String actorId;
    @Enumerated(EnumType.STRING)
    private AuditAction action;
    private String fromStatus;
    private String toStatus;
    private String correlationId;
    private Instant occurredAt;

    AuditEvent(UUID applicationId, String actorId, AuditAction action, String fromStatus, String toStatus,
            String correlationId, Instant occurredAt) {
        this.applicationId = applicationId;
        this.actorId = actorId;
        this.action = action;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.correlationId = correlationId;
        this.occurredAt = occurredAt;
    }

}
