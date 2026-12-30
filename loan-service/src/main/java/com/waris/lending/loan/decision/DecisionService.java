package com.waris.lending.loan.decision;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.waris.lending.loan.application.ApplicationStatus;
import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditEvent;
import com.waris.lending.loan.audit.AuditLog;
import com.waris.lending.loan.consent.ConsentLedger;
import com.waris.lending.loan.shared.Actor;
import com.waris.lending.loan.shared.DomainException;
import com.waris.lending.loan.shared.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Two-person decisions: an analyst proposes, and a different approver confirms or returns. */
@Service
@RequiredArgsConstructor
class DecisionService {

    private final LoanApplicationService applications;
    private final DecisionProposalRepository proposals;
    private final DecisionReviewRepository reviews;
    private final ConsentLedger consents;
    private final AuditLog audit;
    private final Clock clock;

    @Transactional
    void startReview(Actor actor, UUID id) {
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, id);
        consents.requireActive(id);
        applications.move(actor, application, ApplicationStatus.IN_REVIEW, AuditAction.REVIEW_STARTED);
    }

    @Transactional
    DecisionProposal propose(Actor actor, UUID id, DecisionOutcome outcome, String reason) {
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, id);
        requireConsentToApprove(id, outcome);
        applications.move(actor, application, ApplicationStatus.DECISION_PROPOSED, AuditAction.DECISION_PROPOSED);
        return proposals.save(new DecisionProposal(id, outcome, reason.strip(), actor.id(), clock.instant()));
    }

    /** The approver names the proposal they read, so they cannot confirm a newer one by accident. */
    @Transactional
    void review(Actor actor, UUID id, long proposalId, ReviewVerdict verdict, String reason) {
        LoanApplication application = applications.getForStaff(actor, Role.APPROVER, id);
        DecisionProposal proposal = proposals.findFirstByApplicationIdOrderByIdDesc(id)
                .filter(latest -> latest.getId() == proposalId)
                .orElseThrow(() -> DomainException.conflict("This is not the current proposal"));
        if (proposal.getProposedBy().equals(actor.id())) {
            throw DomainException.forbidden("The person who proposed a decision cannot review it");
        }
        if (verdict == ReviewVerdict.RETURN) {
            applications.move(actor, application, ApplicationStatus.IN_REVIEW, AuditAction.DECISION_RETURNED);
        } else {
            requireConsentToApprove(id, proposal.getOutcome());
            applications.move(actor, application, finalStatus(proposal.getOutcome()), AuditAction.DECISION_CONFIRMED);
        }
        reviews.save(new DecisionReview(proposal, verdict, reason.strip(), actor.id(), clock.instant()));
    }

    @Transactional(readOnly = true)
    DecisionProposal currentProposal(Actor actor, UUID id) {
        requireStaffView(actor, id);
        return proposals.findFirstByApplicationIdOrderByIdDesc(id)
                .orElseThrow(() -> DomainException.conflict("No decision has been proposed yet"));
    }

    @Transactional(readOnly = true)
    List<AuditEvent> auditHistory(Actor actor, UUID id) {
        requireStaffView(actor, id);
        return audit.history(id);
    }

    private void requireStaffView(Actor actor, UUID id) {
        applications.getForStaff(actor, actor.roles().contains(Role.APPROVER) ? Role.APPROVER : Role.ANALYST, id);
    }

    /** A rejection may go ahead after consent is withdrawn. An approval may not. */
    private void requireConsentToApprove(UUID id, DecisionOutcome outcome) {
        if (outcome == DecisionOutcome.APPROVE) {
            consents.requireActive(id);
        }
    }

    private static ApplicationStatus finalStatus(DecisionOutcome outcome) {
        return outcome == DecisionOutcome.APPROVE ? ApplicationStatus.APPROVED : ApplicationStatus.REJECTED;
    }

}
