package com.waris.lending.loan.knowledge;

import java.util.List;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Builds both indexes when they are missing or out of date, so a wiped store repairs itself. */
@Slf4j
@Component
@RequiredArgsConstructor
class PolicyIndexer {

    private final PolicyLibrary library;
    private final KeywordIndex keywords;
    private final VectorIndex vectors;

    @Scheduled(fixedDelayString = "${lending.knowledge.refresh:5m}")
    void refresh() {
        List<Clause> clauses = library.all();
        String version = library.version();
        attempt("keyword", () -> {
            if (!keywords.holds(version, clauses.size())) {
                keywords.replace(version, clauses);
                log.info("Built the policy keyword index {}", version);
            }
        });
        if (vectors.isAvailable()) {
            attempt("vector", () -> {
                if (!vectors.holds(version, clauses.size())) {
                    vectors.replace(version, clauses);
                    log.info("Built the policy vector index {}", version);
                }
            });
        }
    }

    /** One failed store must not stop the other. The next round tries again. */
    private static void attempt(String name, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException ex) {
            log.warn("The policy {} index is not ready: {}", name, ex.getClass().getSimpleName());
        }
    }

}
