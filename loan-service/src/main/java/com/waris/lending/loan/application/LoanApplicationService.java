package com.waris.lending.loan.application;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditLog;
import com.waris.lending.loan.consent.ConsentAction;
import com.waris.lending.loan.consent.ConsentEvent;
import com.waris.lending.loan.consent.ConsentLedger;
import com.waris.lending.loan.consent.ConsentPurpose;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What an applicant can do, plus read access for staff. */
@Service
@RequiredArgsConstructor
public class LoanApplicationService {

    private final LoanApplicationRepository applications;
    private final ConsentLedger consents;
    private final AuditLog audit;
    private final Clock clock;

    @Transactional
    public LoanApplication create(Actor actor, ApplicationDetails details) {
        actor.require(Role.APPLICANT);
        LoanApplication application = applications
                .save(new LoanApplication(actor.id(), details, clock.instant()));
        audit.record(application.getId(), actor, AuditAction.APPLICATION_CREATED, null, application.getStatus());
        return application;
    }

    @Transactional
    public LoanApplication edit(Actor actor, UUID id, long expectedVersion, ApplicationDetails details) {
        LoanApplication application = own(actor, applications.findById(id));
        if (application.getVersion() != expectedVersion) {
            throw DomainException.conflict("This application has changed. Reload it and try again");
        }
        application.edit(details, clock.instant());
        audit.record(id, actor, AuditAction.APPLICATION_UPDATED, application.getStatus(), application.getStatus());
        return application;
    }

    @Transactional
    public LoanApplication submit(Actor actor, UUID id) {
        LoanApplication application = own(actor, applications.findById(id));
        consents.requireActive(id);
        return move(actor, application, ApplicationStatus.SUBMITTED, AuditAction.APPLICATION_SUBMITTED);
    }

    @Transactional
    public LoanApplication withdraw(Actor actor, UUID id) {
        LoanApplication application = own(actor, applications.findById(id));
        return move(actor, application, ApplicationStatus.WITHDRAWN, AuditAction.APPLICATION_WITHDRAWN);
    }

    /**
     * Raises the application's version, so a decision that is being saved at the same moment, and that relied on the
     * old consent, fails instead of going through.
     */
    @Transactional
    public ConsentEvent recordConsent(Actor actor, UUID id, ConsentPurpose purpose, ConsentAction action,
            String noticeVersion) {
        LoanApplication application = own(actor, applications.findByIdAndRaiseVersion(id));
        ConsentEvent event = consents.record(id, actor.id(), purpose, action, noticeVersion);
        audit.record(id, actor,
                action == ConsentAction.GRANTED ? AuditAction.CONSENT_GRANTED : AuditAction.CONSENT_REVOKED,
                application.getStatus(), application.getStatus());
        return event;
    }

    /** Applicants see their own applications. Staff see all of them, except drafts that were never submitted. */
    @Transactional(readOnly = true)
    public LoanApplication get(Actor actor, UUID id) {
        return applications.findById(id)
                .filter(application -> application.belongsTo(actor.id()) || visibleToStaff(actor, application))
                .orElseThrow(DomainException::notFound);
    }

    @Transactional(readOnly = true)
    public Page<LoanApplication> list(Actor actor, Pageable page) {
        if (actor.isStaff()) {
            return applications.findByStatusNot(ApplicationStatus.DRAFT, page);
        }
        actor.require(Role.APPLICANT);
        return applications.findByApplicantId(actor.id(), page);
    }

    @Transactional(readOnly = true)
    public List<ConsentEvent> consentHistory(Actor actor, UUID id) {
        return consents.history(get(actor, id).getId());
    }

    /** Accepting an offer needs the applicant's own approved application and current consent. */
    @Transactional
    public LoanApplication getOwnForAcceptance(Actor actor, UUID id) {
        LoanApplication application = own(actor, applications.findByIdAndRaiseVersion(id));
        consents.requireActive(id);
        return application;
    }

    /** Read access for an analyst or approver. */
    @Transactional(readOnly = true)
    public LoanApplication getForStaff(Actor actor, UUID id) {
        return getForStaff(actor, actor.roles().contains(Role.APPROVER) ? Role.APPROVER : Role.ANALYST, id);
    }

    /** For applicant actions on their own application. */
    @Transactional(readOnly = true)
    public LoanApplication getOwn(Actor actor, UUID id) {
        return own(actor, applications.findById(id));
    }

    /** For staff actions. Nobody may work on their own application. */
    @Transactional(readOnly = true)
    public LoanApplication getForStaff(Actor actor, Role role, UUID id) {
        actor.require(role);
        LoanApplication application = get(actor, id);
        if (application.belongsTo(actor.id())) {
            throw DomainException.forbidden("You cannot work on your own application");
        }
        return application;
    }

    @Transactional
    public LoanApplication move(Actor actor, LoanApplication application, ApplicationStatus next, AuditAction action) {
        ApplicationStatus from = application.getStatus();
        application.moveTo(next, clock.instant());
        audit.record(application.getId(), actor, action, from, next);
        return application;
    }

    private static boolean visibleToStaff(Actor actor, LoanApplication application) {
        return actor.isStaff() && application.getStatus() != ApplicationStatus.DRAFT;
    }

    /** Someone else's application looks the same as a missing one, so ids cannot be probed. */
    private static LoanApplication own(Actor actor, Optional<LoanApplication> found) {
        actor.require(Role.APPLICANT);
        return found.filter(application -> application.belongsTo(actor.id())).orElseThrow(DomainException::notFound);
    }

}
