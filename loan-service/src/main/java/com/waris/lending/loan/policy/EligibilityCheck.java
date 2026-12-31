package com.waris.lending.loan.policy;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EligibilityCheck {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID applicationId;
    private String policyVersion;
    private boolean eligible;
    @Getter(AccessLevel.NONE)
    private String failedRules;
    private Instant checkedAt;

    EligibilityCheck(UUID applicationId, String policyVersion, List<EligibilityRule> broken, Instant checkedAt) {
        this.applicationId = applicationId;
        this.policyVersion = policyVersion;
        this.eligible = broken.isEmpty();
        this.failedRules = broken.stream().map(Enum::name).collect(Collectors.joining(","));
        this.checkedAt = checkedAt;
    }

    public List<EligibilityRule> getFailedRules() {
        return failedRules.isEmpty() ? List.of()
                : Arrays.stream(failedRules.split(",")).map(EligibilityRule::valueOf).toList();
    }

}
