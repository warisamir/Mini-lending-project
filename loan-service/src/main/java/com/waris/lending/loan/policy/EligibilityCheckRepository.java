package com.waris.lending.loan.policy;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Append-only: there is no update or delete. */
interface EligibilityCheckRepository extends Repository<EligibilityCheck, Long> {

    EligibilityCheck save(EligibilityCheck check);

    Optional<EligibilityCheck> findFirstByApplicationIdOrderByIdDesc(UUID applicationId);

}
