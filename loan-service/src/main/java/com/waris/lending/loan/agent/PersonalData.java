package com.waris.lending.loan.agent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Finds Indian identity and contact numbers, so that they never reach a model or come back from one. */
public final class PersonalData {

    private static final Map<String, Pattern> PATTERNS = new LinkedHashMap<>();

    static {
        // GSTIN first: it contains a PAN.
        PATTERNS.put("[GSTIN]", Pattern.compile("(?i)\\b\\d{2}[A-Z]{5}\\d{4}[A-Z][A-Z\\d]Z[A-Z\\d]\\b"));
        PATTERNS.put("[PAN]", Pattern.compile("(?i)\\b[A-Z]{5}\\d{4}[A-Z]\\b"));
        PATTERNS.put("[AADHAAR]", Pattern.compile("(?<![\\d.])[2-9]\\d{3}[ -]?\\d{4}[ -]?\\d{4}(?![\\d.])"));
        PATTERNS.put("[PHONE]", Pattern.compile("(?<![\\d.])(?:\\+?91[ -]?)?[6-9]\\d{4}[ -]?\\d{5}(?![\\d.])"));
        // Bank account and other long reference numbers. Amounts have separators or decimals.
        PATTERNS.put("[NUMBER]", Pattern.compile("(?<![\\d.,])\\d{9,18}(?![\\d.,]*\\d)"));
        PATTERNS.put("[EMAIL]", Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+"));
    }

    private PersonalData() {
    }

    public static String mask(String text) {
        String masked = text;
        for (var entry : PATTERNS.entrySet()) {
            masked = entry.getValue().matcher(masked).replaceAll(entry.getKey());
        }
        return masked;
    }

    static boolean isIn(String text) {
        return PATTERNS.values().stream().anyMatch(pattern -> pattern.matcher(text).find());
    }

}
