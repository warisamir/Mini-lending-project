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

/** The second person's answer to a proposal. The database refuses a row where both people are the same. */
@Entity
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class DecisionReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long proposalId;
    private UUID applicationId;
    private String proposedBy;
    @Enumerated(EnumType.STRING)
    private ReviewVerdict verdict;
    private String reason;
    private String reviewedBy;
    private Instant reviewedAt;

    DecisionReview(DecisionProposal proposal, ReviewVerdict verdict, String reason, String reviewedBy,
            Instant reviewedAt) {
        this.proposalId = proposal.getId();
        this.applicationId = proposal.getApplicationId();
        this.proposedBy = proposal.getProposedBy();
        this.verdict = verdict;
        this.reason = reason;
        this.reviewedBy = reviewedBy;
        this.reviewedAt = reviewedAt;
    }

}
