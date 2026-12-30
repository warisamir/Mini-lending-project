package com.waris.lending.loan.decision;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Append-only: there is no update or delete. */
interface DecisionProposalRepository extends Repository<DecisionProposal, Long> {

    DecisionProposal save(DecisionProposal proposal);

    Optional<DecisionProposal> findFirstByApplicationIdOrderByIdDesc(UUID applicationId);

}
