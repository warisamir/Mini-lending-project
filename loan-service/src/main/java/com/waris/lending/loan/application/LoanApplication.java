package com.waris.lending.loan.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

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

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanApplication {

    @Id
    private UUID id;
    @Column(updatable = false)
    private String applicantId;
    private String businessName;
    @Enumerated(EnumType.STRING)
    private BusinessType businessType;
    @Column(precision = 19, scale = 4)
    private BigDecimal requestedAmount;
    private int tenorMonths;
    private String purpose;
    private LocalDate operatingSince;
    @Column(precision = 19, scale = 4)
    private BigDecimal annualTurnover;
    @Enumerated(EnumType.STRING)
    private ApplicationStatus status;
    @Version
    private Long version;
    @Column(updatable = false)
    private Instant createdAt;
    private Instant updatedAt;

    LoanApplication(String applicantId, ApplicationDetails details, Instant now) {
        this.id = UUID.randomUUID();
        this.applicantId = applicantId;
        this.status = ApplicationStatus.DRAFT;
        this.createdAt = now;
        fill(details, now);
    }

    void edit(ApplicationDetails details, Instant now) {
        if (status != ApplicationStatus.DRAFT) {
            throw DomainException.conflict("Only a draft can be edited. This application is " + status);
        }
        fill(details, now);
    }

    public void moveTo(ApplicationStatus next, Instant now) {
        if (!status.canMoveTo(next)) {
            throw DomainException.conflict("An application cannot move from " + status + " to " + next);
        }
        status = next;
        updatedAt = now;
    }

    public boolean belongsTo(String personId) {
        return applicantId.equals(personId);
    }

    private void fill(ApplicationDetails details, Instant now) {
        businessName = details.businessName().strip();
        businessType = details.businessType();
        requestedAmount = details.requestedAmount();
        tenorMonths = details.tenorMonths();
        purpose = details.purpose().strip();
        operatingSince = details.operatingSince();
        annualTurnover = details.annualTurnover();
        updatedAt = now;
    }

}
