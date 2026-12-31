package com.waris.lending.loan.knowledge;

/** One rule of the lending policy or of RBI, the smallest piece an answer can cite. RBI rules are paraphrased. */
public record Clause(String id, String title, String reference, String text) {
}
