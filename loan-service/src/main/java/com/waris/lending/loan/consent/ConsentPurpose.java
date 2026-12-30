package com.waris.lending.loan.consent;

import java.util.EnumSet;
import java.util.Set;

public enum ConsentPurpose {
    APPLICATION_PROCESSING(true),
    CREDIT_BUREAU_CHECK(true),
    /** Optional. Without it, documents are reviewed by people only. */
    AI_DOCUMENT_ANALYSIS(false);

    private final boolean required;

    ConsentPurpose(boolean required) {
        this.required = required;
    }

    static Set<ConsentPurpose> required() {
        Set<ConsentPurpose> purposes = EnumSet.allOf(ConsentPurpose.class);
        purposes.removeIf(purpose -> !purpose.required);
        return purposes;
    }
}
