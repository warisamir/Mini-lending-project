package com.waris.lending.loan.document;

import java.util.Optional;
import java.util.function.Function;

public enum FieldName {
    ACCOUNT_HOLDER(FieldValue::text),
    BUSINESS_NAME(FieldValue::text),
    PERIOD_START(FieldValue::date),
    PERIOD_END(FieldValue::date),
    REGISTRATION_DATE(FieldValue::date),
    FINANCIAL_YEAR(FieldValue::financialYear),
    OPENING_BALANCE(FieldValue::amount),
    CLOSING_BALANCE(FieldValue::amount),
    TOTAL_CREDITS(FieldValue::amount),
    TOTAL_DEBITS(FieldValue::amount),
    ANNUAL_TURNOVER(FieldValue::amount);

    private final Function<String, Optional<String>> reader;

    FieldName(Function<String, Optional<String>> reader) {
        this.reader = reader;
    }

    boolean isAmount() {
        return this == OPENING_BALANCE || this == CLOSING_BALANCE || this == TOTAL_CREDITS || this == TOTAL_DEBITS
                || this == ANNUAL_TURNOVER;
    }

    /** Turns the text of a document into one fixed form. Empty if it is not a value of this kind. */
    Optional<String> read(String text) {
        return reader.apply(text.strip());
    }
}
