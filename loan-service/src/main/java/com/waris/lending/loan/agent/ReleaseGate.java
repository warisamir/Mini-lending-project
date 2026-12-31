package com.waris.lending.loan.agent;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import com.waris.lending.loan.agent.AgentStore.Outcome;
import com.waris.lending.loan.agent.AgentStore.Scorecard;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Decides whether an agent may work on real applications: evaluated, approved by a named person, and switched on. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReleaseGate {

    private static final String GUARD = "system:agent-guard";
    private static final int RUNS_WATCHED = 20;
    private static final int RUNS_NEEDED = 10;

    private final AgentStore store;

    /** Empty if the agent may run. */
    Optional<String> whyBlocked(Agent<?, ?> agent) {
        var state = store.latestSwitch(agent.id());
        if (state.isPresent() && !state.get().enabled()) {
            return Optional.of("The agent is switched off");
        }
        Optional<Long> version = store.findVersion(agent);
        if (version.flatMap(store::latestScorecard).filter(Scorecard::passed).isEmpty()) {
            return Optional.of("This agent version has not passed its evaluation");
        }
        return store.isApproved(version.get()) ? Optional.empty()
                : Optional.of("This agent version is not approved");
    }

    void approve(Actor actor, Agent<?, ?> agent, long scorecardId) {
        actor.require(Role.AI_OWNER);
        Scorecard scorecard = store.findVersion(agent).flatMap(store::latestScorecard)
                .filter(latest -> latest.id() == scorecardId)
                .orElseThrow(() -> DomainException.conflict("This is not the newest scorecard of the current version"));
        if (!scorecard.passed()) {
            throw DomainException.conflict("A failed evaluation cannot be approved");
        }
        store.approve(scorecard, actor.id());
    }

    void set(Actor actor, AgentId agent, boolean enabled, String reason) {
        actor.require(Role.AI_OWNER);
        store.addSwitch(agent, enabled, reason, actor.id());
    }

    /** Switches an agent off by itself when at least half of its recent answers were unusable. Only a person can undo it. */
    void watch(AgentId agent) {
        List<Outcome> recent = store.recentOutcomes(agent, RUNS_WATCHED);
        if (recent.size() >= RUNS_NEEDED
                && Collections.frequency(recent, Outcome.INVALID_OUTPUT) * 2 >= recent.size()) {
            store.addSwitch(agent, false, "Too many unusable answers", GUARD);
            log.error("Agent {} was switched off: too many unusable answers", agent);
        }
    }

}
