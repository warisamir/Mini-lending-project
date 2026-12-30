package com.waris.lending.loan.agent;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Runs the test sets of the named agents with the real model, prints the scores and exits. It releases nothing: only an
 * AI owner can do that.
 * docker compose run --rm loan-service --spring.profiles.active=agent-check --agent=DOCUMENT --agent=CREDIT_MEMO
 */
@Component
@Profile("agent-check")
class AgentCheck implements ApplicationRunner {

    private final List<Agent<?, ?>> agents;
    private final AgentEvaluator evaluator;

    AgentCheck(ObjectProvider<Agent<?, ?>> agents, AgentEvaluator evaluator) {
        this.agents = agents.stream().toList();
        this.evaluator = evaluator;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> names = args.getOptionValues("agent");
        if (names == null) {
            throw new IllegalArgumentException("Name an agent, for example --agent=DOCUMENT");
        }
        for (String name : names) {
            Agent<?, ?> agent = agents.stream().filter(one -> one.id() == AgentId.valueOf(name)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(name + " is not built yet"));
            AgentEvaluator.Score score = evaluator.score(agent);
            System.out.println(name + ": passed=" + score.passed() + " " + score.passRates());
            score.failures().forEach(failure -> System.out.println("  " + failure));
        }
    }

}
