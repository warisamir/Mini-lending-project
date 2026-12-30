package com.waris.lending.loan.offer;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

interface LoanRepository extends Repository<Loan, UUID> {

    Loan save(Loan loan);

    Optional<Loan> findByApplicationId(UUID applicationId);

}
