package com.waris.lending.loan.knowledge;

import java.util.List;

import com.waris.lending.loan.agent.AgentResult.Accepted;
import com.waris.lending.loan.agent.AgentResult.ManualReview;
import com.waris.lending.loan.agent.AgentRunner;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets staff ask what the rules say. */
@RestController
@RequestMapping("/api/v1/policy")
@RequiredArgsConstructor
class PolicyController {

    enum Status {
        ANSWERED,
        /** The rules do not cover the question. */
        NOT_FOUND,
        /** The AI gave no usable answer, so staff read the clauses themselves. */
        CLAUSES_ONLY
    }

    record Question(@NotBlank @Size(max = 500) String question) {
    }

    /** {@code clauses} are the cited ones for an answer, otherwise the closest ones. */
    record Answer(Status status, String answer, String reason, List<Clause> clauses) {
    }

    private final PolicyAgent agent;
    private final AgentRunner runner;

    @PostMapping("/questions")
    Answer ask(@AuthenticationPrincipal Jwt token, @Valid @RequestBody Question request) {
        if (!Actor.from(token).isStaff()) {
            throw DomainException.forbidden("Only staff can ask about the policy");
        }
        var input = agent.prepare(new PolicyAgent.Input(request.question(), List.of()));
        var result = runner.run(agent, input, null);
        if (result instanceof ManualReview<PolicyAgent.Output> refused) {
            return new Answer(Status.CLAUSES_ONLY, null, refused.reason(), input.clauses());
        }
        var output = ((Accepted<PolicyAgent.Output>) result).output();
        if (!output.hasAnswer()) {
            return new Answer(Status.NOT_FOUND, null, "The rules do not cover this question", input.clauses());
        }
        return new Answer(Status.ANSWERED, output.answer(), null, input.clauses().stream()
                .filter(clause -> output.citations().contains(clause.id())).toList());
    }

}
