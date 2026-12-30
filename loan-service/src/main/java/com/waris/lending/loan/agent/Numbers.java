package com.waris.lending.loan.agent;

import java.math.BigDecimal;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Finds numbers that a model made up. */
public final class Numbers {

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");

    private Numbers() {
    }

    /** The numbers in {@code text} that {@code source} does not contain. 10,00,000 and 1000000.00 are the same. */
    public static Set<String> missing(String text, String source) {
        Set<String> numbers = in(text);
        numbers.removeAll(in(source));
        return numbers;
    }

    private static Set<String> in(String text) {
        Set<String> numbers = new TreeSet<>();
        NUMBER.matcher(text.replaceAll("(?<=\\d),(?=\\d)", "")).results()
                .forEach(match -> numbers.add(new BigDecimal(match.group()).stripTrailingZeros().toPlainString()));
        return numbers;
    }

}
