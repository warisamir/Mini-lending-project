package com.waris.lending.loan.document;

/** One value from a document, in a fixed form, with the page and the words it was read from. */
public record DocumentField(FieldName name, String value, String page, String quote) {
}
