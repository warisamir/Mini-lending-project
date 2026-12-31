package com.waris.lending.loan.document;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The model copies a value as it is written; this class, not the model, works out what it means. */
final class FieldValue {

    private static final Pattern AMOUNT = Pattern.compile(
            "(?:Rs\\.?|INR|₹)?\\s*(-?)\\s*(\\d{1,3}(?:,\\d{2,3})+|\\d+)(\\.\\d{1,2})?\\s*(?:/-)?\\s*(Cr|Dr)?\\.?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR = Pattern.compile("(?:F\\.?Y\\.?\\s*)?(20\\d{2})\\s*[-–/]\\s*(?:20)?(\\d{2})",
            Pattern.CASE_INSENSITIVE);
    /** Indian documents write the day first. */
    private static final List<DateTimeFormatter> DATES = Stream
            .of("d/M/uuuu", "d-M-uuuu", "d.M.uuuu", "uuuu-M-d", "d MMM uuuu", "d-MMM-uuuu", "d MMMM uuuu",
                    "MMMM d, uuuu")
            .map(pattern -> new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
                    .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT))
            .toList();

    private FieldValue() {
    }

    static Optional<String> text(String text) {
        return text.isEmpty() || text.length() > 200 ? Optional.empty() : Optional.of(text.replaceAll("\\s+", " "));
    }

    static Optional<String> amount(String text) {
        Matcher match = AMOUNT.matcher(text);
        if (!match.matches()) {
            return Optional.empty();
        }
        String decimals = match.group(3) == null ? "" : match.group(3);
        BigDecimal value = new BigDecimal(match.group(2).replace(",", "") + decimals).setScale(2);
        boolean overdrawn = !match.group(1).isEmpty() || "dr".equalsIgnoreCase(match.group(4));
        return Optional.of((overdrawn ? value.negate() : value).toPlainString());
    }

    static Optional<String> date(String text) {
        for (DateTimeFormatter format : DATES) {
            try {
                return Optional.of(LocalDate.parse(text, format).toString());
            } catch (DateTimeParseException ex) {
                // Try the next format.
            }
        }
        return Optional.empty();
    }

    /** For example 2025-26. */
    static Optional<String> financialYear(String text) {
        Matcher match = YEAR.matcher(text);
        return match.matches() && (Integer.parseInt(match.group(1)) + 1) % 100 == Integer.parseInt(match.group(2))
                ? Optional.of(match.group(1) + "-" + match.group(2))
                : Optional.empty();
    }

}
