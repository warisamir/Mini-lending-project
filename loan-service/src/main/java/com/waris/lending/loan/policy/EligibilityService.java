package com.waris.lending.loan.policy;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import com.waris.lending.platform.web.DomainException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EligibilityService {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final EligibilityCheckRepository checks;
    private final LendingPolicy policy;
    private final Clock clock;

    @Transactional
    public EligibilityCheck check(UUID applicationId, EligibilityRule.Request request) {
        LocalDate today = LocalDate.now(clock.withZone(INDIA));
        return checks.save(new EligibilityCheck(applicationId, policy.version(),
                EligibilityRule.brokenBy(request, policy, today), clock.instant()));
    }

    @Transactional(readOnly = true)
    public Optional<EligibilityCheck> latest(UUID applicationId) {
        return checks.findFirstByApplicationIdOrderByIdDesc(applicationId);
    }

    /** Fails unless the newest check passed under the policy in force now. */
    @Transactional(readOnly = true)
    public void requireEligible(UUID applicationId) {
        EligibilityCheck check = latest(applicationId)
                .filter(latest -> latest.getPolicyVersion().equals(policy.version()))
                .orElseThrow(() -> DomainException.conflict("The policy has changed. Run the eligibility check again"));
        if (!check.isEligible()) {
            throw DomainException.notEligible("The application breaks these rules: " + check.getFailedRules());
        }
    }

}
