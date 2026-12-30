package com.waris.lending.loan.agent;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.waris.lending.loan.agent.AgentResult.Accepted;
import com.waris.lending.loan.agent.AgentResult.ManualReview;
import com.waris.lending.loan.agent.AgentStore.Outcome;
import com.waris.lending.loan.agent.AgentStore.Purpose;
import com.waris.lending.loan.agent.AgentStore.Run;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only way to run an agent. Every limit and check is here, so no agent can skip one. Any failure becomes manual
 * review, never an error for the borrower. Must not be called inside a database transaction.
 */
@Slf4j
@Component
public class AgentRunner {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final int ATTEMPTS = 2;

    private final ReleaseGate gate;
    private final AgentStore store;
    private final AiProvider provider;
    private final AgentLimits limits;
    private final Validator validator;
    private final JsonMapper json;
    private final Clock clock;

    AgentRunner(ReleaseGate gate, AgentStore store, ObjectProvider<AiProvider> provider, AgentLimits limits,
            Validator validator, JsonMapper json, Clock clock) {
        this.gate = gate;
        this.store = store;
        this.provider = provider.getIfAvailable();
        this.limits = limits;
        this.validator = validator;
        this.json = json.rebuild().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
        this.clock = clock;
    }

    public <I, O extends AgentOutput> AgentResult<O> run(Agent<I, O> agent, I input, UUID applicationId) {
        Optional<String> blocked = gate.whyBlocked(agent);
        if (blocked.isPresent()) {
            return new ManualReview<>(blocked.get());
        }
        return attempt(agent, input, applicationId, Purpose.LIVE);
    }

    /** For evaluation only: skips the release gate, because an agent is evaluated before its release. */
    <I, O extends AgentOutput> AgentResult<O> evaluate(Agent<I, O> agent, I input) {
        return attempt(agent, input, null, Purpose.EVAL);
    }

    private <I, O extends AgentOutput> AgentResult<O> attempt(Agent<I, O> agent, I input, UUID applicationId,
            Purpose purpose) {
        if (provider == null) {
            return new ManualReview<>("No AI model is configured");
        }
        String data = PersonalData.mask(json.writeValueAsString(input));
        if (data.length() > limits.maxInputCharacters()) {
            return new ManualReview<>("The input is too long for an agent");
        }
        long version = store.register(agent);
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            if (store.tokensSince(LocalDate.now(clock.withZone(INDIA)).atStartOfDay(INDIA).toInstant())
                    >= limits.dailyTokens()) {
                return new ManualReview<>("The daily AI budget is used up");
            }
            long start = System.nanoTime();
            AiProvider.Reply reply;
            try {
                reply = provider.complete(Prompt.build(agent, data, limits.maxOutputTokens()));
            } catch (RuntimeException ex) {
                log.warn("Agent {} got no answer: {}", agent.id(), ex.getClass().getSimpleName());
                store.addRun(new Run(agent.id(), version, applicationId, purpose, Outcome.PROVIDER_ERROR,
                        Prompt.sha256(data), null, ex.getClass().getSimpleName(), 0, millisSince(start)));
                return new ManualReview<>("The AI model did not answer");
            }
            List<String> problems = new ArrayList<>();
            O output = check(agent, input, reply.text(), problems);
            long run = store.addRun(new Run(agent.id(), version, applicationId, purpose,
                    problems.isEmpty() ? Outcome.ACCEPTED : Outcome.INVALID_OUTPUT, Prompt.sha256(data),
                    PersonalData.mask(reply.text()), String.join("; ", problems), reply.tokens(),
                    millisSince(start)));
            if (problems.isEmpty()) {
                return new Accepted<>(output, run);
            }
        }
        if (purpose == Purpose.LIVE) {
            gate.watch(agent.id());
        }
        return new ManualReview<>("The agent's answer failed its checks");
    }

    private <I, O extends AgentOutput> O check(Agent<I, O> agent, I input, String text, List<String> problems) {
        if (PersonalData.isIn(text)) {
            problems.add("contains personal data");
        }
        O output;
        try {
            output = json.readValue(text, agent.outputType());
        } catch (JacksonException ex) {
            problems.add("is not the agreed JSON");
            return null;
        }
        if (output == null) {
            problems.add("is empty");
            return null;
        }
        validator.validate(output)
                .forEach(broken -> problems.add(broken.getPropertyPath() + " " + broken.getMessage()));
        List<String> citations = output.citations();
        Set<String> sources = agent.sources(input);
        if (citations == null || citations.isEmpty()) {
            if (output.hasAnswer()) {
                problems.add("cites no source");
            }
        } else if (!sources.containsAll(citations)) {
            problems.add("cites a source it was not given");
        }
        if (problems.isEmpty()) {
            problems.addAll(agent.problems(input, output));
        }
        return output;
    }

    private static long millisSince(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

}
