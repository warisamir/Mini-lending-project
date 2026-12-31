package com.waris.lending.loan.document;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** The Indian tax numbers in a text. A GSTIN is a state code, the PAN of its owner and three more characters. */
public record TaxNumbers(Set<String> gstins, Set<String> pans) {

    private static final Pattern GSTIN = Pattern.compile("\\b\\d{2}[A-Z]{5}\\d{4}[A-Z][A-Z\\d]Z[A-Z\\d]\\b");
    private static final Pattern PAN = Pattern.compile("\\b[A-Z]{5}\\d{4}[A-Z]\\b");
    private static final int BASE = 36;

    public static TaxNumbers in(String text) {
        String capitals = text.toUpperCase(Locale.ROOT);
        return new TaxNumbers(all(GSTIN, capitals), all(PAN, capitals));
    }

    /** Finds typing mistakes. It does not show that the number was ever issued. */
    public static boolean hasValidCheckDigit(String gstin) {
        int sum = 0;
        for (int i = 0; i < gstin.length() - 1; i++) {
            int product = Character.digit(gstin.charAt(i), BASE) * (i % 2 + 1);
            sum += product / BASE + product % BASE;
        }
        return Character.digit(gstin.charAt(gstin.length() - 1), BASE) == (BASE - sum % BASE) % BASE;
    }

    public static String panOf(String gstin) {
        return gstin.substring(2, 12);
    }

    /** The PANs of the businesses: those inside a GSTIN, or else the only PAN in the text. */
    public Set<String> businessPans() {
        Set<String> found = new TreeSet<>();
        gstins.forEach(gstin -> found.add(panOf(gstin)));
        return found.isEmpty() && pans.size() == 1 ? pans : found;
    }

    private static Set<String> all(Pattern pattern, String text) {
        Set<String> found = new TreeSet<>();
        pattern.matcher(text).results().forEach(match -> found.add(match.group()));
        return found;
    }

}
