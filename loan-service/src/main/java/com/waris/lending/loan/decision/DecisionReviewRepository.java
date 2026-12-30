package com.waris.lending.loan.decision;

import org.springframework.data.repository.Repository;

/** Append-only: there is no update or delete. */
interface DecisionReviewRepository extends Repository<DecisionReview, Long> {

    DecisionReview save(DecisionReview review);

}
