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
import com.waris.lending.loan.offer.OfferService;
import com.waris.lending.loan.policy.EligibilityCheck;
import com.waris.lending.loan.policy.EligibilityRule;
import com.waris.lending.loan.policy.EligibilityService;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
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
    private final EligibilityService eligibility;
    private final OfferService offers;
    private final AuditLog audit;
    private final Clock clock;

    @Transactional
    void startReview(Actor actor, UUID id) {
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, id);
        consents.requireActive(id);
        applications.move(actor, application, ApplicationStatus.IN_REVIEW, AuditAction.REVIEW_STARTED);
        runEligibilityCheck(actor, application);
    }

    /** Runs automatically when a review starts. Needed again only if the policy changes during the review. */
    @Transactional
    EligibilityCheck checkEligibility(Actor actor, UUID id) {
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, id);
        if (application.getStatus() != ApplicationStatus.IN_REVIEW) {
            throw DomainException.conflict("Eligibility is checked during review only");
        }
        return runEligibilityCheck(actor, application);
    }

    @Transactional(readOnly = true)
    EligibilityCheck latestEligibility(Actor actor, UUID id) {
        requireStaffView(actor, id);
        return eligibility.latest(id)
                .orElseThrow(() -> DomainException.conflict("Eligibility has not been checked yet"));
    }

    @Transactional
    DecisionProposal propose(Actor actor, UUID id, DecisionOutcome outcome, String reason) {
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, id);
        requireReadyToApprove(id, outcome);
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
            requireReadyToApprove(id, proposal.getOutcome());
            applications.move(actor, application, finalStatus(proposal.getOutcome()), AuditAction.DECISION_CONFIRMED);
            if (proposal.getOutcome() == DecisionOutcome.APPROVE) {
                offers.createFor(application);
            }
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

    private EligibilityCheck runEligibilityCheck(Actor actor, LoanApplication application) {
        EligibilityCheck check = eligibility.check(application.getId(),
                new EligibilityRule.Request(application.getRequestedAmount(), application.getTenorMonths(),
                        application.getOperatingSince(), application.getAnnualTurnover()));
        audit.record(application.getId(), actor, AuditAction.ELIGIBILITY_CHECKED, application.getStatus(),
                application.getStatus());
        return check;
    }

    /** An approval needs current consent and a passed check. A rejection needs neither. */
    private void requireReadyToApprove(UUID id, DecisionOutcome outcome) {
        if (outcome == DecisionOutcome.APPROVE) {
            consents.requireActive(id);
            eligibility.requireEligible(id);
        }
    }

    private static ApplicationStatus finalStatus(DecisionOutcome outcome) {
        return outcome == DecisionOutcome.APPROVE ? ApplicationStatus.APPROVED : ApplicationStatus.REJECTED;
    }

}
