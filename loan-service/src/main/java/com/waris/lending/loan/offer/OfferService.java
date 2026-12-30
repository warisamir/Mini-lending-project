package com.waris.lending.loan.offer;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditLog;
import com.waris.lending.loan.policy.LendingPolicy;
import com.waris.lending.loan.shared.Actor;
import com.waris.lending.loan.shared.DomainException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OfferService {

    private final LoanOfferRepository offers;
    private final LoanRepository loans;
    private final LoanApplicationService applications;
    private final LendingPolicy policy;
    private final AuditLog audit;
    private final Clock clock;

    /** Part of the approval: an approved application always has an offer. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void createFor(LoanApplication application) {
        offers.save(new LoanOffer(application.getId(), application.getRequestedAmount(), application.getTenorMonths(),
                policy, clock.instant()));
    }

    @Transactional(readOnly = true)
    public LoanOffer get(Actor actor, UUID applicationId) {
        applications.get(actor, applicationId);
        return offers.findByApplicationId(applicationId)
                .orElseThrow(() -> DomainException.conflict("There is no offer for this application"));
    }

    /** The borrower names the offer they read. */
    @Transactional
    public Loan accept(Actor actor, UUID applicationId, long offerId) {
        LoanApplication application = applications.getOwnForAcceptance(actor, applicationId);
        LoanOffer offer = get(actor, applicationId);
        Instant now = clock.instant();
        if (offer.getId() != offerId) {
            throw DomainException.conflict("This is not the current offer");
        }
        if (offer.isExpired(now)) {
            throw DomainException.conflict("The offer has expired");
        }
        if (loans.findByApplicationId(applicationId).isPresent()) {
            throw DomainException.conflict("The offer is already accepted");
        }
        audit.record(applicationId, actor, AuditAction.OFFER_ACCEPTED, application.getStatus(),
                application.getStatus());
        return loans.save(new Loan(offer, actor.id(), now));
    }

}
