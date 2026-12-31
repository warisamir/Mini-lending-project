package com.waris.lending.loan.agent;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.waris.lending.loan.agent.AgentStore.Scorecard;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** For the person who owns the AI agents. */
@RestController
@RequestMapping("/api/v1/agents")
class AgentController {

    private final List<Agent<?, ?>> agents;
    private final AgentStore store;
    private final ReleaseGate gate;
    private final AgentEvaluator evaluator;

    AgentController(ObjectProvider<Agent<?, ?>> agents, AgentStore store, ReleaseGate gate,
            AgentEvaluator evaluator) {
        this.agents = agents.stream().toList();
        this.store = store;
        this.gate = gate;
        this.evaluator = evaluator;
    }

    /** {@code blocked} is null when the agent works on real applications. */
    record AgentView(AgentId agent, String version, String model, String blocked) {
    }

    record ScorecardView(long id, boolean passed, @JsonRawValue String passRates, @JsonRawValue String failures,
            Instant createdAt) {

        static ScorecardView of(Scorecard card) {
            return new ScorecardView(card.id(), card.passed(), card.passRates(), card.failures(), card.createdAt());
        }

    }

    record ApprovalRequest(@NotNull Long scorecardId) {
    }

    record SwitchRequest(@NotNull Boolean enabled, @NotBlank @Size(max = 500) String reason) {
    }

    @GetMapping
    List<AgentView> list(@AuthenticationPrincipal Jwt token) {
        Actor.from(token).require(Role.AI_OWNER);
        return Arrays.stream(AgentId.values()).map(id -> agents.stream().filter(agent -> agent.id() == id).findFirst()
                .map(agent -> new AgentView(id, agent.version(), agent.model(), gate.whyBlocked(agent).orElse(null)))
                .orElse(new AgentView(id, null, null, id.needsNoModel() ? "Runs as fixed checks, without AI" : "Not built yet"))).toList();
    }

    @PostMapping("/{id}/evaluations")
    @ResponseStatus(HttpStatus.CREATED)
    ScorecardView evaluate(@AuthenticationPrincipal Jwt token, @PathVariable AgentId id) {
        return ScorecardView.of(evaluator.evaluate(Actor.from(token), find(id)));
    }

    @PostMapping("/{id}/approvals")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void approve(@AuthenticationPrincipal Jwt token, @PathVariable AgentId id,
            @Valid @RequestBody ApprovalRequest request) {
        gate.approve(Actor.from(token), find(id), request.scorecardId());
    }

    @PostMapping("/{id}/switch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void set(@AuthenticationPrincipal Jwt token, @PathVariable AgentId id, @Valid @RequestBody SwitchRequest request) {
        gate.set(Actor.from(token), id, request.enabled(), request.reason());
    }

    private Agent<?, ?> find(AgentId id) {
        return agents.stream().filter(agent -> agent.id() == id).findFirst()
                .orElseThrow(() -> DomainException.notFound("This agent is not built yet"));
    }

}
