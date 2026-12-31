package com.waris.lending.loan.memo;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import com.waris.lending.loan.agent.AgentResult.Accepted;
import com.waris.lending.loan.agent.AgentResult.ManualReview;
import com.waris.lending.loan.agent.AgentRunner;
import com.waris.lending.loan.application.ApplicationStatus;
import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditLog;
import com.waris.lending.loan.check.ReviewChecks;
import com.waris.lending.loan.consent.ConsentLedger;
import com.waris.lending.loan.consent.ConsentPurpose;
import com.waris.lending.loan.document.DocumentService;
import com.waris.lending.loan.policy.EligibilityService;
import com.waris.lending.loan.shared.Fact;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Drafts a credit memo for staff. The facts are always given, with or without a memo. */
@RestController
@RequestMapping("/api/v1/applications/{applicationId}/memo")
@RequiredArgsConstructor
class MemoController {

    enum Status {
        DRAFTED,
        /** The AI wrote no usable memo, so the analyst works from the facts. */
        FACTS_ONLY
    }

    record MemoView(Status status, String reason, MemoAgent.Output memo, List<Fact> facts, Instant createdAt) {

        static MemoView of(MemoStore.Memo memo) {
            return new MemoView(Status.DRAFTED, null, memo.text(), memo.facts(), memo.createdAt());
        }

    }

    private final LoanApplicationService applications;
    private final ConsentLedger consents;
    private final EligibilityService eligibility;
    private final DocumentService documents;
    private final ReviewChecks checks;
    private final MemoAgent agent;
    private final AgentRunner runner;
    private final MemoStore store;
    private final AuditLog audit;
    private final TransactionTemplate transaction;

    @PostMapping
    MemoView draft(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId) {
        Actor actor = Actor.from(token);
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, applicationId);
        if (application.getStatus() != ApplicationStatus.IN_REVIEW) {
            throw DomainException.conflict("A memo is written during review only");
        }
        consents.requireActive(applicationId, EnumSet.of(ConsentPurpose.AI_DOCUMENT_ANALYSIS));
        var check = eligibility.latest(applicationId)
                .orElseThrow(() -> DomainException.conflict("Eligibility has not been checked yet"));
        List<Fact> facts = FactFinder.find(application, check, documents.documents(applicationId),
                checks.run(application).all());
        var result = runner.run(agent, agent.prepare(new MemoAgent.Input(facts)), applicationId);
        if (result instanceof ManualReview<MemoAgent.Output> refused) {
            return new MemoView(Status.FACTS_ONLY, refused.reason(), null, facts, null);
        }
        var accepted = (Accepted<MemoAgent.Output>) result;
        transaction.executeWithoutResult(status -> {
            store.add(applicationId, accepted.runId(), facts, accepted.output(), actor.id());
            audit.record(applicationId, actor, AuditAction.MEMO_DRAFTED_BY_AI, application.getStatus(),
                    application.getStatus());
        });
        return latest(applicationId);
    }

    /** The newest memo. Its facts show what was known when it was written. */
    @GetMapping
    MemoView current(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId) {
        applications.getForStaff(Actor.from(token), applicationId);
        return latest(applicationId);
    }

    private MemoView latest(UUID applicationId) {
        return store.latest(applicationId).map(MemoView::of)
                .orElseThrow(() -> DomainException.notFound("No memo has been written yet"));
    }

}
