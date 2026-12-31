package com.waris.lending.loan.agent;

import java.time.Instant;
import java.util.List;

/**
 * What A12 found. {@code runs} counts the live runs of the period. {@code unreadAnswers} counts accepted answers of older
 * agent versions, whose citations can no longer be checked.
 */
record GovernanceReport(long id, Instant periodStart, Instant periodEnd, int runs, int unreadAnswers, String startedBy,
        List<Finding> findings) {

    record Finding(Kind kind, AgentId agent, String detail) {
    }

    enum Kind {
        UNAPPROVED_VERSION("Switch the agent off and find out how it could run without a release."),
        RAN_WHILE_OFF("Find out how the agent could run, and have its answers checked by a person."),
        MISSING_CITATION("Switch the agent off and have these answers checked by a person."),
        DRIFT("Evaluate the agent again. Switch it off if it no longer passes."),
        MANY_RETURNS("Compare the returned proposals with their memos. Switch the agent off if the memos mislead."),
        OLD_EVALUATION("Evaluate the agent again: the provider may have changed the model.");

        private final String recommendation;

        Kind(String recommendation) {
            this.recommendation = recommendation;
        }

        String recommendation() {
            return recommendation;
        }
    }

}
