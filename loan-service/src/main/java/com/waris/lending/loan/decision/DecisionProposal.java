package com.waris.lending.loan.decision;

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

/** An analyst's proposed decision. It has no effect until a second person confirms it. */
@Entity
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class DecisionProposal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID applicationId;
    @Enumerated(EnumType.STRING)
    private DecisionOutcome outcome;
    private String reason;
    private String proposedBy;
    private Instant proposedAt;

    DecisionProposal(UUID applicationId, DecisionOutcome outcome, String reason, String proposedBy,
            Instant proposedAt) {
        this.applicationId = applicationId;
        this.outcome = outcome;
        this.reason = reason;
        this.proposedBy = proposedBy;
        this.proposedAt = proposedAt;
    }

}
