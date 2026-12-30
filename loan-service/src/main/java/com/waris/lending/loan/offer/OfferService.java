package com.waris.lending.loan.offer;

import java.time.Clock;
import java.util.UUID;

import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.policy.LendingPolicy;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OfferService {

    private final LoanOfferRepository offers;
    private final LoanApplicationService applications;
    private final LendingPolicy policy;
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
        return forApplication(applicationId);
    }

    /** The offer the borrower read, if it can still be accepted. */
    @Transactional(readOnly = true)
    public LoanOffer requireOpen(UUID applicationId, long offerId) {
        LoanOffer offer = forApplication(applicationId);
        if (offer.getId() != offerId) {
            throw DomainException.conflict("This is not the current offer");
        }
        if (offer.isExpired(clock.instant())) {
            throw DomainException.conflict("The offer has expired");
        }
        return offer;
    }

    /** For use after the caller has checked access. */
    @Transactional(readOnly = true)
    public LoanOffer forApplication(UUID applicationId) {
        return offers.findByApplicationId(applicationId)
                .orElseThrow(() -> DomainException.conflict("There is no offer for this application"));
    }

}
