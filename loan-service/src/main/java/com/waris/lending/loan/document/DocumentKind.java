package com.waris.lending.loan.document;

import java.util.List;

public enum DocumentKind {
    BANK_STATEMENT(FieldName.ACCOUNT_HOLDER, FieldName.PERIOD_START, FieldName.PERIOD_END, FieldName.OPENING_BALANCE,
            FieldName.CLOSING_BALANCE, FieldName.TOTAL_CREDITS, FieldName.TOTAL_DEBITS),
    GST_ANNUAL_RETURN(FieldName.BUSINESS_NAME, FieldName.FINANCIAL_YEAR, FieldName.ANNUAL_TURNOVER),
    REGISTRATION_CERTIFICATE(FieldName.BUSINESS_NAME, FieldName.REGISTRATION_DATE);

    private final List<FieldName> fields;

    DocumentKind(FieldName... fields) {
        this.fields = List.of(fields);
    }

    /** What to read from such a document. Identity and account numbers are left out on purpose. */
    public List<FieldName> fields() {
        return fields;
    }
}
