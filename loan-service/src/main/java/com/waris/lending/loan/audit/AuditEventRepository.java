package com.waris.lending.loan.audit;

import java.util.List;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Append-only: there is no update or delete. */
interface AuditEventRepository extends Repository<AuditEvent, Long> {

    AuditEvent save(AuditEvent event);

    List<AuditEvent> findByApplicationIdOrderById(UUID applicationId);

}
