package com.waris.lending.loan.application;

import static com.waris.lending.loan.application.ApplicationStatus.APPROVED;
import static com.waris.lending.loan.application.ApplicationStatus.DECISION_PROPOSED;
import static com.waris.lending.loan.application.ApplicationStatus.DRAFT;
import static com.waris.lending.loan.application.ApplicationStatus.IN_REVIEW;
import static com.waris.lending.loan.application.ApplicationStatus.REJECTED;
import static com.waris.lending.loan.application.ApplicationStatus.SUBMITTED;
import static com.waris.lending.loan.application.ApplicationStatus.WITHDRAWN;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ApplicationStatusTest {

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> ALLOWED = Map.of(
            DRAFT, Set.of(SUBMITTED, WITHDRAWN),
            SUBMITTED, Set.of(IN_REVIEW, WITHDRAWN),
            IN_REVIEW, Set.of(DECISION_PROPOSED, WITHDRAWN),
            DECISION_PROPOSED, Set.of(APPROVED, REJECTED, IN_REVIEW, WITHDRAWN),
            APPROVED, Set.of(),
            REJECTED, Set.of(),
            WITHDRAWN, Set.of());

    /** Checks all 49 pairs, so a new move cannot be added by accident. */
    @ParameterizedTest
    @EnumSource
    void allowsOnlyTheListedMoves(ApplicationStatus from) {
        for (ApplicationStatus to : ApplicationStatus.values()) {
            assertThat(from.canMoveTo(to)).as("%s to %s", from, to).isEqualTo(ALLOWED.get(from).contains(to));
        }
    }

}
