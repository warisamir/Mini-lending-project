package com.waris.lending.loan.servicing;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface LoanRepository extends Repository<Loan, UUID> {

    Loan save(Loan loan);

    Optional<Loan> findById(UUID id);

    Optional<Loan> findByApplicationId(UUID applicationId);

    /** Two payments of one loan must be split one after the other, because each split depends on the last. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT loan FROM Loan loan WHERE loan.id = :id")
    Optional<Loan> findAndLock(UUID id);

}
