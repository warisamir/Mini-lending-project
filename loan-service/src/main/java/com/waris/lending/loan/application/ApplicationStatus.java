package com.waris.lending.loan.application;

import java.util.Set;

/** The steps of a loan application, and the only moves allowed between them. */
public enum ApplicationStatus {
    DRAFT,
    SUBMITTED,
    IN_REVIEW,
    DECISION_PROPOSED,
    APPROVED,
    REJECTED,
    WITHDRAWN;

    public boolean canMoveTo(ApplicationStatus next) {
        return allowedNext().contains(next);
    }

    private Set<ApplicationStatus> allowedNext() {
        return switch (this) {
            case DRAFT -> Set.of(SUBMITTED, WITHDRAWN);
            case SUBMITTED -> Set.of(IN_REVIEW, WITHDRAWN);
            case IN_REVIEW -> Set.of(DECISION_PROPOSED, WITHDRAWN);
            // Back to IN_REVIEW when the approver returns the proposal.
            case DECISION_PROPOSED -> Set.of(APPROVED, REJECTED, IN_REVIEW, WITHDRAWN);
            case APPROVED, REJECTED, WITHDRAWN -> Set.of();
        };
    }
}
