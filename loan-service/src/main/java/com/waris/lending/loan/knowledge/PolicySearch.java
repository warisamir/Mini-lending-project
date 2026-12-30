package com.waris.lending.loan.knowledge;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;

import com.waris.lending.loan.agent.PersonalData;
import com.waris.lending.platform.web.DomainException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Finds the clauses that fit a question, by words and by meaning. Either half is enough if the other is down. */
@Slf4j
@Component
@RequiredArgsConstructor
class PolicySearch {

    static final int RESULTS = 8;
    private static final int CANDIDATES = 10;
    /** The usual constant of reciprocal rank fusion: a clause that both lists rank well wins. */
    private static final double RANK_OFFSET = 60;

    private final PolicyLibrary library;
    private final KeywordIndex keywords;
    private final VectorIndex vectors;

    List<Clause> find(String question) {
        // The embedding model is outside our network.
        String safe = PersonalData.mask(question);
        Optional<List<String>> byWords = attempt("keyword",
                () -> keywords.search(library.version(), safe, CANDIDATES));
        Optional<List<String>> byMeaning = vectors.isAvailable()
                ? attempt("vector", () -> vectors.search(library.version(), safe, CANDIDATES))
                : Optional.empty();
        if (byWords.isEmpty() && byMeaning.isEmpty()) {
            throw DomainException.unavailable("Policy search is not available right now");
        }
        return merge(byWords.orElse(List.of()), byMeaning.orElse(List.of())).stream().limit(RESULTS)
                .flatMap(id -> library.find(id).stream()).toList();
    }

    /** Reciprocal rank fusion. */
    static List<String> merge(List<String> first, List<String> second) {
        Map<String, Double> scores = new HashMap<>();
        for (List<String> list : List.of(first, second)) {
            for (int rank = 0; rank < list.size(); rank++) {
                scores.merge(list.get(rank), 1 / (RANK_OFFSET + rank + 1), Double::sum);
            }
        }
        return scores.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).toList();
    }

    private static Optional<List<String>> attempt(String name, Callable<List<String>> search) {
        try {
            return Optional.of(search.call());
        } catch (Exception ex) {
            log.warn("Policy {} search failed: {}", name, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

}
