package com.waris.lending.loan.offer;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Append-only: there is no update or delete. */
interface LoanOfferRepository extends Repository<LoanOffer, Long> {

    LoanOffer save(LoanOffer offer);

    Optional<LoanOffer> findByApplicationId(UUID applicationId);

}
