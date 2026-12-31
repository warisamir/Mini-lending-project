package com.waris.lending.loan.agent;

/** The agents of docs/agents.md that work on loans. A11 and A12 check these and are not agents themselves here. */
public enum AgentId {
    INTAKE,
    DOCUMENT,
    /** Runs as fixed checks without a model, see the check package. */
    BUSINESS_VERIFICATION,
    CASH_FLOW,
    /** Runs as fixed checks without a model, see the check package. */
    FRAUD_SIGNALS,
    POLICY,
    CREDIT_MEMO,
    COMPLIANCE_REVIEW,
    SERVICING,
    BORROWER_SUPPORT;

    boolean needsNoModel() {
        return this == BUSINESS_VERIFICATION || this == FRAUD_SIGNALS;
    }
}
