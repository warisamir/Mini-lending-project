package com.waris.lending.loan.memo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.document.DocumentKind;
import com.waris.lending.loan.document.DocumentReading;
import com.waris.lending.loan.document.DocumentService.Uploaded;
import com.waris.lending.loan.document.FieldName;
import com.waris.lending.loan.memo.Fact.Kind;
import com.waris.lending.loan.policy.EligibilityCheck;
import com.waris.lending.loan.policy.EligibilityRule;
import com.waris.lending.loan.shared.Rupees;

/**
 * Turns an application and its documents into numbered facts. Every calculation and comparison is here, so the model only
 * has to put them into words. Names are compared here and never shown to the model.
 */
final class FactFinder {

    /** PILOT DEFAULT: a declared turnover may be this much above what a document shows before it is a concern. */
    private static final BigDecimal TOLERANCE_PERCENT = new BigDecimal(20);
    /** The only fact that holds text written by the applicant. */
    static final String PURPOSE = "purpose";
    private static final BigDecimal HUNDRED = new BigDecimal(100);
    private static final BigDecimal DAYS_IN_YEAR = new BigDecimal(365);

    private final LoanApplication application;
    private final List<Fact> facts = new ArrayList<>();

    private FactFinder(LoanApplication application) {
        this.application = application;
    }

    static List<Fact> find(LoanApplication application, EligibilityCheck check, List<Uploaded> documents) {
        var finder = new FactFinder(application);
        finder.application();
        finder.rules(check);
        for (DocumentKind kind : DocumentKind.values()) {
            finder.documents(kind, documents.stream().filter(document -> document.kind() == kind).toList());
        }
        return List.copyOf(finder.facts);
    }

    private void application() {
        fact("loan", "The applicant asks for " + Rupees.format(application.getRequestedAmount()) + " for "
                + application.getTenorMonths() + " months.");
        fact(PURPOSE, "Purpose, in the applicant's words: " + application.getPurpose());
        fact("business", "The type of business is " + words(application.getBusinessType())
                + ". It says that it has operated since " + application.getOperatingSince() + ".");
        fact("declared-turnover",
                "Yearly turnover declared by the applicant: " + Rupees.format(application.getAnnualTurnover()) + ".");
        if (application.getAnnualTurnover().signum() > 0) {
            fact("loan-to-turnover", "The loan is " + percent(application.getRequestedAmount(),
                    application.getAnnualTurnover()) + "% of the declared yearly turnover.");
        }
    }

    private void rules(EligibilityCheck check) {
        if (check.isEligible()) {
            good("policy-rules", "The application meets all " + EligibilityRule.values().length + " policy rules.");
        }
        for (EligibilityRule rule : check.getFailedRules()) {
            concern("rule-" + slug(rule), "The application breaks a policy rule: " + words(rule) + ".");
        }
    }

    private void documents(DocumentKind kind, List<Uploaded> uploaded) {
        String id = slug(kind);
        if (uploaded.isEmpty()) {
            concern(id + "-missing", "No " + words(kind) + " was uploaded.");
            return;
        }
        Optional<DocumentReading> newest = uploaded.stream().map(Uploaded::reading).flatMap(Optional::stream)
                .findFirst();
        long unread = uploaded.size() - (newest.isPresent() ? 1 : 0);
        if (unread > 0) {
            concern(id + "-unread", unread + " uploaded " + words(kind)
                    + (unread == 1 ? " is" : " documents are") + " not used here, so a person must read "
                    + (unread == 1 ? "it." : "them."));
        }
        newest.ifPresent(reading -> {
            switch (kind) {
                case BANK_STATEMENT -> bankStatement(id, reading);
                case GST_ANNUAL_RETURN -> gstReturn(id, reading);
                case REGISTRATION_CERTIFICATE -> certificate(id, reading);
            }
            for (FieldName name : reading.missing()) {
                concern(id + "-no-" + slug(name), "The " + words(name) + " was not found in the " + words(kind) + ".");
            }
            for (int i = 0; i < reading.warnings().size(); i++) {
                concern(id + "-warning-" + (char) ('a' + i), "In the " + words(kind) + ": " + reading.warnings().get(i)
                        + ".");
            }
        });
    }

    private void bankStatement(String id, DocumentReading reading) {
        name(id, reading, FieldName.ACCOUNT_HOLDER);
        Optional<LocalDate> start = reading.date(FieldName.PERIOD_START);
        Optional<LocalDate> end = reading.date(FieldName.PERIOD_END);
        Optional<BigDecimal> credits = reading.amount(FieldName.TOTAL_CREDITS);
        reading.amount(FieldName.CLOSING_BALANCE).ifPresent(balance -> add(new Fact(id + "-closing-balance",
                (balance.signum() < 0 ? "The bank account is overdrawn at the end of the statement: "
                        : "Closing balance of the bank statement: ") + Rupees.format(balance.abs()) + ".",
                balance.signum() < 0 ? Kind.CONCERN : Kind.PLAIN)));
        if (start.isPresent() && end.isPresent() && !start.get().isAfter(end.get())) {
            long days = ChronoUnit.DAYS.between(start.get(), end.get()) + 1;
            fact(id + "-period", "The bank statement covers " + days + " days, from " + start.get() + " to "
                    + end.get() + ".");
            credits.ifPresent(total -> {
                BigDecimal yearly = total.multiply(DAYS_IN_YEAR).divide(new BigDecimal(days), 0, RoundingMode.HALF_UP);
                turnover(id + "-credits", "Money paid into the bank account in " + days + " days was "
                        + Rupees.format(total) + ", which is about "
                        + Rupees.format(yearly.setScale(-3, RoundingMode.HALF_UP)) + " for a full year", yearly);
            });
        }
    }

    private void gstReturn(String id, DocumentReading reading) {
        name(id, reading, FieldName.BUSINESS_NAME);
        reading.amount(FieldName.ANNUAL_TURNOVER)
                .ifPresent(turnover -> turnover(id + "-turnover", "The GST annual return"
                        + reading.text(FieldName.FINANCIAL_YEAR).map(year -> " for " + year).orElse("")
                        + " shows a turnover of " + Rupees.format(turnover), turnover));
    }

    private void certificate(String id, DocumentReading reading) {
        name(id, reading, FieldName.BUSINESS_NAME);
        reading.date(FieldName.REGISTRATION_DATE).ifPresent(date -> {
            boolean later = date.isAfter(application.getOperatingSince());
            add(new Fact(id + "-date", "The business was registered on " + date
                    + (later ? ", which is after the start date that the applicant gave."
                            : ", not after the start date that the applicant gave."),
                    later ? Kind.CONCERN : Kind.GOOD));
        });
    }

    private void turnover(String id, String text, BigDecimal shown) {
        BigDecimal limit = shown.multiply(HUNDRED.add(TOLERANCE_PERCENT)).divide(HUNDRED);
        boolean tooLow = application.getAnnualTurnover().compareTo(limit) > 0;
        String declared = "the declared turnover of " + Rupees.format(application.getAnnualTurnover());
        add(new Fact(id, text + (tooLow ? ". That is a concern: " + declared + " is more than " + TOLERANCE_PERCENT
                + "% above it." : ". This supports " + declared + "."),
                tooLow ? Kind.CONCERN : Kind.GOOD));
    }

    private void name(String id, DocumentReading reading, FieldName field) {
        reading.text(field).ifPresent(name -> {
            boolean same = normal(name).equals(normal(application.getBusinessName()));
            add(new Fact(id + "-name", "The name on the " + words(reading.kind())
                    + (same ? " matches the application." : " is not the business name in the application."),
                    same ? Kind.GOOD : Kind.CONCERN));
        });
    }

    private void fact(String id, String text) {
        add(new Fact(id, text, Kind.PLAIN));
    }

    private void good(String id, String text) {
        add(new Fact(id, text, Kind.GOOD));
    }

    private void concern(String id, String text) {
        add(new Fact(id, text, Kind.CONCERN));
    }

    private void add(Fact fact) {
        facts.add(fact);
    }

    private static String percent(BigDecimal part, BigDecimal whole) {
        return part.multiply(HUNDRED).divide(whole, 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static String words(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', ' ').replace("gst", "GST").replace("llp", "LLP");
    }

    private static String slug(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** The same name can be written in several ways, such as "M/s. Sharma Textiles Pvt. Ltd." */
    private static String normal(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("^\\s*m/s\\.?\\s*", "").replace("&", " and ")
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").replaceAll("\\bpvt\\b", "private")
                .replaceAll("\\bltd\\b", "limited").strip();
    }

}
