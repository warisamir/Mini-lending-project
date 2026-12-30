package com.waris.lending.loan.document;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** What the document agent found in one document. */
public record DocumentReading(DocumentKind kind, List<DocumentField> fields) {

    public Optional<String> text(FieldName name) {
        return fields.stream().filter(field -> field.name() == name).map(DocumentField::value).findFirst();
    }

    public Optional<BigDecimal> amount(FieldName name) {
        return text(name).map(BigDecimal::new);
    }

    public Optional<LocalDate> date(FieldName name) {
        return text(name).map(LocalDate::parse);
    }

    public List<FieldName> missing() {
        return kind.fields().stream().filter(name -> text(name).isEmpty()).toList();
    }

    /** Values that cannot all be right: either the document or the reading is wrong. */
    public List<String> warnings() {
        List<String> warnings = new ArrayList<>();
        if (kind == DocumentKind.BANK_STATEMENT && missing().stream().noneMatch(FieldName::isAmount)) {
            BigDecimal expected = amount(FieldName.OPENING_BALANCE).orElseThrow()
                    .add(amount(FieldName.TOTAL_CREDITS).orElseThrow())
                    .subtract(amount(FieldName.TOTAL_DEBITS).orElseThrow().abs());
            if (expected.compareTo(amount(FieldName.CLOSING_BALANCE).orElseThrow()) != 0) {
                warnings.add("The opening balance, credits and debits do not add up to the closing balance");
            }
        }
        Optional<LocalDate> start = date(FieldName.PERIOD_START);
        Optional<LocalDate> end = date(FieldName.PERIOD_END);
        if (start.isPresent() && end.isPresent() && start.get().isAfter(end.get())) {
            warnings.add("The statement period ends before it starts");
        }
        return warnings;
    }

}
