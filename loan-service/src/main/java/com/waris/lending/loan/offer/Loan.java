package com.waris.lending.loan.offer;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Created when the borrower accepts an offer. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Loan {

    @Id
    private UUID id;
    private UUID applicationId;
    private Long offerId;
    private String borrowerId;
    @Enumerated(EnumType.STRING)
    private LoanStatus status;
    @Version
    private Long version;
    private Instant acceptedAt;

    Loan(LoanOffer offer, String borrowerId, Instant now) {
        this.id = UUID.randomUUID();
        this.applicationId = offer.getApplicationId();
        this.offerId = offer.getId();
        this.borrowerId = borrowerId;
        this.status = LoanStatus.AWAITING_DISBURSEMENT;
        this.acceptedAt = now;
    }

}
