package com.waris.lending.loan.decision;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditEvent;
import com.waris.lending.loan.policy.EligibilityCheck;
import com.waris.lending.loan.policy.EligibilityRule;
import com.waris.lending.platform.web.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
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

/** Staff endpoints. */
@RestController
@RequestMapping("/api/v1/applications/{id}")
@RequiredArgsConstructor
class DecisionController {

    private final DecisionService service;

    record ProposalRequest(@NotNull DecisionOutcome outcome, @NotBlank @Size(max = 2000) String reason) {
    }

    record ReviewRequest(@NotNull Long proposalId, @NotNull ReviewVerdict verdict,
            @NotBlank @Size(max = 2000) String reason) {
    }

    record ProposalView(long id, DecisionOutcome outcome, String reason, String proposedBy, Instant proposedAt) {

        static ProposalView of(DecisionProposal proposal) {
            return new ProposalView(proposal.getId(), proposal.getOutcome(), proposal.getReason(),
                    proposal.getProposedBy(), proposal.getProposedAt());
        }

    }

    record AuditView(String actorId, AuditAction action, String fromStatus, String toStatus, String correlationId,
            Instant occurredAt) {

        static AuditView of(AuditEvent event) {
            return new AuditView(event.getActorId(), event.getAction(), event.getFromStatus(), event.getToStatus(),
                    event.getCorrelationId(), event.getOccurredAt());
        }

    }

    record EligibilityView(boolean eligible, List<EligibilityRule> failedRules, String policyVersion,
            Instant checkedAt) {

        static EligibilityView of(EligibilityCheck check) {
            return new EligibilityView(check.isEligible(), check.getFailedRules(), check.getPolicyVersion(),
                    check.getCheckedAt());
        }

    }

    @PostMapping("/start-review")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void startReview(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        service.startReview(Actor.from(token), id);
    }

    @PostMapping("/eligibility-checks")
    @ResponseStatus(HttpStatus.CREATED)
    EligibilityView checkEligibility(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return EligibilityView.of(service.checkEligibility(Actor.from(token), id));
    }

    @GetMapping("/eligibility-checks/latest")
    EligibilityView latestEligibility(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return EligibilityView.of(service.latestEligibility(Actor.from(token), id));
    }

    @PostMapping("/proposals")
    @ResponseStatus(HttpStatus.CREATED)
    ProposalView propose(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
            @Valid @RequestBody ProposalRequest request) {
        return ProposalView.of(service.propose(Actor.from(token), id, request.outcome(), request.reason()));
    }

    @GetMapping("/proposals/current")
    ProposalView currentProposal(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return ProposalView.of(service.currentProposal(Actor.from(token), id));
    }

    @PostMapping("/reviews")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void review(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
            @Valid @RequestBody ReviewRequest request) {
        service.review(Actor.from(token), id, request.proposalId(), request.verdict(), request.reason());
    }

    @GetMapping("/audit-events")
    List<AuditView> auditEvents(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return service.auditHistory(Actor.from(token), id).stream().map(AuditView::of).toList();
    }

}
