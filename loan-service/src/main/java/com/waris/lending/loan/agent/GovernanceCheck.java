package com.waris.lending.loan.agent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.waris.lending.loan.agent.AgentStore.Outcome;
import com.waris.lending.loan.agent.GovernanceReport.Finding;
import com.waris.lending.loan.agent.GovernanceReport.Kind;
import com.waris.lending.loan.agent.GovernanceStore.LiveRun;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * A12: looks for trouble in the records of the released agents. It is plain code, so no text in a record can talk it out
 * of a finding, and it only reports: a person decides whether to switch an agent off.
 */
@Component
class GovernanceCheck {

    // PILOT DEFAULTS, to be reviewed once there are enough real runs.
    private static final Duration PERIOD = Duration.ofDays(7);
    private static final Duration COMPARED_WITH = Duration.ofDays(30);
    private static final Duration EVALUATION_LASTS = Duration.ofDays(90);
    /** Fewer runs than this say nothing about a trend. */
    private static final int ENOUGH = 20;
    private static final double SHARE_CHANGE = 0.10;
    private static final double RETURNED_SHARE = 0.30;
    private static final double TIMES_SLOWER = 2;
    private static final double SLOWER_BY_MS = 1000;
    private static final int IDS_SHOWN = 20;

    private final List<Agent<?, ?>> agents;
    private final AgentStore agentStore;
    private final ReleaseGate gate;
    private final GovernanceStore store;
    private final JsonMapper json;
    private final Clock clock;

    GovernanceCheck(ObjectProvider<Agent<?, ?>> agents, AgentStore agentStore, ReleaseGate gate, GovernanceStore store,
            JsonMapper json, Clock clock) {
        this.agents = agents.stream().toList();
        this.agentStore = agentStore;
        this.gate = gate;
        this.store = store;
        this.json = json;
        this.clock = clock;
    }

    /** Covers the last week, or more if the last report is older, so no run is ever skipped. */
    GovernanceReport run(String startedBy) {
        Instant end = clock.instant();
        Instant start = store.latest().map(GovernanceReport::periodEnd).filter(end.minus(PERIOD)::isAfter)
                .orElse(end.minus(PERIOD));
        var review = new Review(start);
        store.forEachLiveRun(start.minus(COMPARED_WITH), review::add);
        List<Finding> findings = review.findings();
        returns(start.minus(COMPARED_WITH)).ifPresent(findings::add);
        oldEvaluations(end, findings);
        return store.add(start, end, review.runs, review.unread, startedBy, findings);
    }

    private Optional<Finding> returns(Instant since) {
        var reviews = store.reviewsWithMemo(since);
        if (reviews.total() < ENOUGH || share(reviews.returned(), reviews.total()) < RETURNED_SHARE) {
            return Optional.empty();
        }
        return Optional.of(new Finding(Kind.MANY_RETURNS, AgentId.CREDIT_MEMO,
                "The second person returned %d of %d proposals for applications with an AI memo"
                        .formatted(reviews.returned(), reviews.total())));
    }

    private void oldEvaluations(Instant now, List<Finding> findings) {
        for (Agent<?, ?> agent : agents) {
            if (gate.whyBlocked(agent).isEmpty()) {
                agentStore.findVersion(agent).flatMap(agentStore::latestScorecard)
                        .filter(card -> card.createdAt().isBefore(now.minus(EVALUATION_LASTS)))
                        .ifPresent(card -> findings.add(new Finding(Kind.OLD_EVALUATION, agent.id(),
                                "The agent is in use, but was last evaluated on " + card.createdAt())));
            }
        }
    }

    private static double share(int part, int whole) {
        return (double) part / whole;
    }

    /** One pass over the runs: single faults in the period, and the period against the time before it. */
    private final class Review {

        private final Instant start;
        private final Map<Long, Agent<?, ?>> current = new HashMap<>();
        private final Map<Kind, Map<AgentId, List<Long>>> faults = new EnumMap<>(Kind.class);
        private final Map<AgentId, Totals> before = new EnumMap<>(AgentId.class);
        private final Map<AgentId, Totals> during = new EnumMap<>(AgentId.class);
        private int runs;
        private int unread;

        private Review(Instant start) {
            this.start = start;
            agents.forEach(agent -> agentStore.findVersion(agent).ifPresent(id -> current.put(id, agent)));
        }

        private void add(LiveRun run) {
            boolean inPeriod = !run.createdAt().isBefore(start);
            Totals totals = (inPeriod ? during : before).computeIfAbsent(run.agent(), id -> new Totals());
            totals.runs++;
            totals.latencyMs += run.latencyMs();
            Optional<? extends AgentOutput> answer = Optional.empty();
            switch (run.outcome()) {
                case INVALID_OUTPUT -> totals.invalid++;
                case PROVIDER_ERROR -> totals.errors++;
                case ACCEPTED -> {
                    answer = read(run);
                    if (answer.isPresent()) {
                        totals.answers++;
                        totals.empty += answer.get().hasAnswer() ? 0 : 1;
                    }
                }
            }
            if (!inPeriod) {
                return;
            }
            runs++;
            if (!run.released()) {
                fault(Kind.UNAPPROVED_VERSION, run);
            }
            if (run.switchedOff()) {
                fault(Kind.RAN_WHILE_OFF, run);
            }
            if (run.outcome() == Outcome.ACCEPTED && answer.isEmpty()) {
                unread++;
            }
            answer.filter(output -> output.hasAnswer() && output.citations().isEmpty())
                    .ifPresent(output -> fault(Kind.MISSING_CITATION, run));
        }

        /** Empty if another version wrote it: the shape of its answers may have been different. */
        private Optional<? extends AgentOutput> read(LiveRun run) {
            Agent<?, ?> agent = current.get(run.versionId());
            if (agent == null || run.output() == null) {
                return Optional.empty();
            }
            try {
                return Optional.ofNullable(json.readValue(run.output(), agent.outputType()));
            } catch (JacksonException ex) {
                return Optional.empty();
            }
        }

        private void fault(Kind kind, LiveRun run) {
            faults.computeIfAbsent(kind, key -> new EnumMap<>(AgentId.class))
                    .computeIfAbsent(run.agent(), key -> new ArrayList<>()).add(run.id());
        }

        private List<Finding> findings() {
            List<Finding> findings = new ArrayList<>();
            faults.forEach((kind, byAgent) -> byAgent.forEach((agent, ids) -> findings.add(new Finding(kind, agent,
                    ids.size() + " live runs, with the ids " + ids.stream().limit(IDS_SHOWN).map(String::valueOf)
                            .collect(Collectors.joining(", ")) + (ids.size() > IDS_SHOWN ? " and more" : "")))));
            during.forEach((agent, now) -> {
                Totals old = before.getOrDefault(agent, new Totals());
                rise("Unusable answers", old.invalid, old.runs, now.invalid, now.runs)
                        .ifPresent(text -> findings.add(new Finding(Kind.DRIFT, agent, text)));
                rise("Failed calls to the model", old.errors, old.runs, now.errors, now.runs)
                        .ifPresent(text -> findings.add(new Finding(Kind.DRIFT, agent, text)));
                change("Answers that found nothing", old.empty, old.answers, now.empty, now.answers)
                        .ifPresent(text -> findings.add(new Finding(Kind.DRIFT, agent, text)));
                slower(old, now).ifPresent(text -> findings.add(new Finding(Kind.DRIFT, agent, text)));
            });
            return findings;
        }

        private Optional<String> rise(String what, int oldPart, int oldAll, int newPart, int newAll) {
            return change(what, oldPart, oldAll, newPart, newAll)
                    .filter(text -> share(newPart, newAll) > share(oldPart, oldAll));
        }

        /** In either direction: an agent that suddenly always finds something may have started to guess. */
        private Optional<String> change(String what, int oldPart, int oldAll, int newPart, int newAll) {
            if (oldAll < ENOUGH || newAll < ENOUGH
                    || Math.abs(share(newPart, newAll) - share(oldPart, oldAll)) < SHARE_CHANGE) {
                return Optional.empty();
            }
            return Optional.of("%s went from %.0f%% to %.0f%%".formatted(what, 100 * share(oldPart, oldAll),
                    100 * share(newPart, newAll)));
        }

        private Optional<String> slower(Totals old, Totals now) {
            if (old.runs < ENOUGH || now.runs < ENOUGH) {
                return Optional.empty();
            }
            double was = (double) old.latencyMs / old.runs;
            double is = (double) now.latencyMs / now.runs;
            return is < was * TIMES_SLOWER || is - was < SLOWER_BY_MS ? Optional.empty()
                    : Optional.of("An answer took %.1f s on average, before %.1f s".formatted(is / 1000, was / 1000));
        }

    }

    private static final class Totals {

        private int runs;
        private int invalid;
        private int errors;
        /** Accepted answers that could be read, and how many of them found nothing. */
        private int answers;
        private int empty;
        private long latencyMs;

    }

}
