package com.waris.lending.loan.consent;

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

/** One grant or revocation, with the version of the notice the person saw. */
@Entity
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConsentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID applicationId;
    private String subjectId;
    @Enumerated(EnumType.STRING)
    private ConsentPurpose purpose;
    @Enumerated(EnumType.STRING)
    private ConsentAction action;
    private String noticeVersion;
    private Instant recordedAt;

    ConsentEvent(UUID applicationId, String subjectId, ConsentPurpose purpose, ConsentAction action,
            String noticeVersion, Instant recordedAt) {
        this.applicationId = applicationId;
        this.subjectId = subjectId;
        this.purpose = purpose;
        this.action = action;
        this.noticeVersion = noticeVersion;
        this.recordedAt = recordedAt;
    }

}
