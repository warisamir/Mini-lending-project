package com.waris.lending.loan.check;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Compares business names, which can be written in several ways, such as "M/s. Sharma Textiles Pvt. Ltd." */
final class BusinessNames {

    private static final int TYPING_MISTAKES = 2;
    /** Says what kind of business it is, not which one. */
    private static final Set<String> LEGAL_FORMS = Set.of("private", "limited", "llp", "company", "co", "and", "the");

    private BusinessNames() {
    }

    static boolean same(String one, String other) {
        return normal(one).equals(normal(other));
    }

    /** Close enough to be the same business, but only a person can say so. */
    static boolean similar(String one, String other) {
        Set<String> first = words(one);
        Set<String> second = words(other);
        if (first.isEmpty() || second.isEmpty()) {
            return false;
        }
        Set<String> shared = new TreeSet<>(first);
        shared.retainAll(second);
        return shared.size() * 2 >= Math.max(first.size(), second.size())
                || distance(String.join("", first), String.join("", second)) <= TYPING_MISTAKES;
    }

    static boolean appearsIn(String name, String text) {
        return (" " + normal(text) + " ").contains(" " + normal(name) + " ");
    }

    private static Set<String> words(String name) {
        Set<String> words = new TreeSet<>(Arrays.asList(normal(name).split(" ")));
        words.removeAll(LEGAL_FORMS);
        words.remove("");
        return words;
    }

    private static String normal(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("^\\s*m/s\\.?\\s*", "").replace("&", " and ")
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").replaceAll("\\bpvt\\b", "private")
                .replaceAll("\\bltd\\b", "limited").strip();
    }

    /** How many letters must be changed, added or removed. */
    private static int distance(String one, String other) {
        int[] row = new int[other.length() + 1];
        Arrays.setAll(row, i -> i);
        for (int i = 1; i <= one.length(); i++) {
            int diagonal = row[0];
            row[0] = i;
            for (int j = 1; j <= other.length(); j++) {
                int replaced = diagonal + (one.charAt(i - 1) == other.charAt(j - 1) ? 0 : 1);
                diagonal = row[j];
                row[j] = Math.min(replaced, Math.min(row[j], row[j - 1]) + 1);
            }
        }
        return row[other.length()];
    }

}
