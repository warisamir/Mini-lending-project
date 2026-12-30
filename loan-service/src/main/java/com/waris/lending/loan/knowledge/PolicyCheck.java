package com.waris.lending.loan.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import com.waris.lending.loan.agent.AgentEvaluator;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Measures search and answers on the fixed question set with the real model, prints the result and exits. It releases
 * nothing: only an AI owner can do that.
 * docker compose run --rm loan-service --spring.profiles.active=policy-check
 */
@Component
@Profile("policy-check")
@RequiredArgsConstructor
class PolicyCheck implements ApplicationRunner {

    private final PolicyIndexer indexer;
    private final PolicyLibrary library;
    private final PolicySearch search;
    private final KeywordIndex keywords;
    private final VectorIndex vectors;
    private final PolicyAgent agent;
    private final AgentEvaluator evaluator;

    /** The share of questions for which every needed clause was found, and the questions that missed one. */
    record Recall(double rate, List<String> missed) {
    }

    @Override
    public void run(ApplicationArguments args) {
        indexer.refresh();
        String version = library.version();
        print("Recall, words only", recall(question -> keywords.search(version, question, PolicySearch.RESULTS)));
        if (vectors.isAvailable()) {
            print("Recall, meaning only", recall(question -> vectors.search(version, question, PolicySearch.RESULTS)));
        }
        print("Recall, both", recall(question -> search.find(question).stream().map(Clause::id).toList()));
        AgentEvaluator.Score score = evaluator.score(agent);
        System.out.println("Answers: passed=" + score.passed() + " " + score.passRates());
        score.failures().forEach(failure -> System.out.println("  " + failure));
    }

    Recall recall(Function<String, List<String>> search) {
        List<String> missed = new ArrayList<>();
        int questions = 0;
        for (AgentEvaluator.Case one : evaluator.cases(agent)) {
            if (!one.cites().isEmpty()) {
                questions++;
                if (!search.apply(one.input().path("question").asString()).containsAll(one.cites())) {
                    missed.add(one.name());
                }
            }
        }
        return new Recall((double) (questions - missed.size()) / questions, missed);
    }

    private static void print(String name, Recall recall) {
        System.out.printf("%s: %.0f%% %s%n", name, recall.rate() * 100, recall.missed());
    }

}
