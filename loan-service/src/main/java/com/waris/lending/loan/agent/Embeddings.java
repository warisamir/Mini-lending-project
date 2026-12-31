package com.waris.lending.loan.agent;

import java.util.List;

/** Turns text into vectors, so that texts with a similar meaning lie close together. Mask personal data first. */
public interface Embeddings {

    String model();

    /** One vector per text, in the same order. */
    List<float[]> embed(List<String> texts);

}
