package com.waris.lending.loan.consent;

import java.util.EnumSet;
import java.util.Set;

public enum ConsentPurpose {
    APPLICATION_PROCESSING(true, "handling the application"),
    CREDIT_BUREAU_CHECK(true, "checking the credit history"),
    /** Optional. Without it, documents are reviewed by people only. */
    AI_DOCUMENT_ANALYSIS(false, "AI reading the documents");

    private final boolean required;
    /** For messages that people read. */
    private final String description;

    ConsentPurpose(boolean required, String description) {
        this.required = required;
        this.description = description;
    }

    String description() {
        return description;
    }

    static Set<ConsentPurpose> required() {
        Set<ConsentPurpose> purposes = EnumSet.allOf(ConsentPurpose.class);
        purposes.removeIf(purpose -> !purpose.required);
        return purposes;
    }
}
