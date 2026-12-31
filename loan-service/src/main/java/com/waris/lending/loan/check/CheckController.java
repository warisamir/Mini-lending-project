package com.waris.lending.loan.check;

import java.util.EnumSet;
import java.util.UUID;

import com.waris.lending.loan.agent.AgentResult.Accepted;
import com.waris.lending.loan.agent.AgentResult.ManualReview;
import com.waris.lending.loan.agent.AgentRunner;
import com.waris.lending.loan.application.ApplicationStatus;
import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditLog;
import com.waris.lending.loan.check.CheckStore.Analysis;
import com.waris.lending.loan.check.CheckStore.Saved;
import com.waris.lending.loan.check.ReviewChecks.Findings;
import com.waris.lending.loan.consent.ConsentLedger;
import com.waris.lending.loan.consent.ConsentPurpose;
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

/** Checks the business, its cash flow and its documents for staff. Only the words about the cash flow need the AI. */
@RestController
@RequestMapping("/api/v1/applications/{applicationId}/checks")
@RequiredArgsConstructor
class CheckController {

    private final LoanApplicationService applications;
    private final ConsentLedger consents;
    private final ReviewChecks checks;
    private final CashFlowAgent agent;
    private final AgentRunner runner;
    private final CheckStore store;
    private final AuditLog audit;
    private final TransactionTemplate transaction;

    @PostMapping
    Saved run(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId) {
        Actor actor = Actor.from(token);
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, applicationId);
        if (application.getStatus() != ApplicationStatus.IN_REVIEW) {
            throw DomainException.conflict("The checks are run during review only");
        }
        consents.requireActive(applicationId, EnumSet.of(ConsentPurpose.APPLICATION_PROCESSING));
        Findings findings = checks.run(application);
        Analysis analysis = explain(applicationId, findings);
        transaction.executeWithoutResult(status -> {
            store.add(applicationId, findings, analysis, actor.id());
            audit.record(applicationId, actor, AuditAction.REVIEW_CHECKS_RUN, application.getStatus(),
                    application.getStatus());
        });
        return latest(applicationId);
    }

    /** The newest result, as it was found at that time. */
    @GetMapping
    Saved current(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId) {
        applications.getForStaff(Actor.from(token), applicationId);
        return latest(applicationId);
    }

    private Analysis explain(UUID applicationId, Findings findings) {
        if (findings.cashFlow().stream().noneMatch(fact -> fact.id().equals("cash-totals"))) {
            return new Analysis(null, null, "There are no transactions to explain");
        }
        if (!consents.isActive(applicationId, ConsentPurpose.AI_DOCUMENT_ANALYSIS)) {
            return new Analysis(null, null, "The applicant has not allowed AI to read the documents");
        }
        var result = runner.run(agent, new CashFlowAgent.Input(findings.cashFlow()), applicationId);
        if (result instanceof ManualReview<CashFlowAgent.Output> refused) {
            return new Analysis(null, null, refused.reason());
        }
        var accepted = (Accepted<CashFlowAgent.Output>) result;
        return new Analysis(accepted.runId(), accepted.output(), null);
    }

    private Saved latest(UUID applicationId) {
        return store.latest(applicationId)
                .orElseThrow(() -> DomainException.notFound("The checks have not been run yet"));
    }

}
