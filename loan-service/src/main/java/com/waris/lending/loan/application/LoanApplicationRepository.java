package com.waris.lending.loan.application;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface LoanApplicationRepository extends Repository<LoanApplication, UUID> {

    LoanApplication save(LoanApplication application);

    Optional<LoanApplication> findById(UUID id);

    /** Raises the version on commit even if the application itself does not change. */
    @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
    @Query("select a from LoanApplication a where a.id = :id")
    Optional<LoanApplication> findByIdAndRaiseVersion(UUID id);

    Page<LoanApplication> findByApplicantId(String applicantId, Pageable page);

    Page<LoanApplication> findByStatusNot(ApplicationStatus status, Pageable page);

}
