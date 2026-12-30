package com.waris.lending.loan.servicing;

import java.time.Instant;
import java.util.UUID;

import com.waris.lending.loan.offer.LoanOffer;
import com.waris.lending.platform.web.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Created when the borrower accepts an offer. Balances live in the ledger, not here. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Loan {

    @Id
    private UUID id;
    @Column(updatable = false)
    private UUID applicationId;
    @Column(updatable = false)
    private Long offerId;
    @Column(updatable = false)
    private String borrowerId;
    @Enumerated(EnumType.STRING)
    private LoanStatus status;
    @Version
    private Long version;
    @Column(updatable = false)
    private Instant acceptedAt;
    /** The payout now in force. Results of an earlier, failed payout no longer match it. */
    private UUID payoutId;
    private Instant disbursedAt;

    Loan(LoanOffer offer, String borrowerId, Instant now) {
        this.id = UUID.randomUUID();
        this.applicationId = offer.getApplicationId();
        this.offerId = offer.getId();
        this.borrowerId = borrowerId;
        this.status = LoanStatus.AWAITING_DISBURSEMENT;
        this.payoutId = UUID.randomUUID();
        this.acceptedAt = now;
    }

    void disbursed(Instant now) {
        move(LoanStatus.AWAITING_DISBURSEMENT, LoanStatus.ACTIVE);
        disbursedAt = now;
    }

    void disbursementFailed() {
        move(LoanStatus.AWAITING_DISBURSEMENT, LoanStatus.DISBURSEMENT_FAILED);
    }

    void retryDisbursement() {
        move(LoanStatus.DISBURSEMENT_FAILED, LoanStatus.AWAITING_DISBURSEMENT);
        payoutId = UUID.randomUUID();
    }

    void close() {
        move(LoanStatus.ACTIVE, LoanStatus.CLOSED);
    }

    private void move(LoanStatus from, LoanStatus to) {
        if (status != from) {
            throw DomainException.conflict("The loan is " + status + ", not " + from);
        }
        status = to;
    }

}
