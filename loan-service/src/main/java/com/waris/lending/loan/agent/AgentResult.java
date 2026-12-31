package com.waris.lending.loan.agent;

/** Either a checked output, or the reason why a person must do this work. */
public sealed interface AgentResult<O> {

    record Accepted<O>(O output, long runId) implements AgentResult<O> {
    }

    record ManualReview<O>(String reason) implements AgentResult<O> {
    }

}
