package com.waris.lending.loan.consent;

import java.util.List;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Append-only: there is no update or delete. */
interface ConsentEventRepository extends Repository<ConsentEvent, Long> {

    ConsentEvent save(ConsentEvent event);

    List<ConsentEvent> findByApplicationIdOrderById(UUID applicationId);

}
