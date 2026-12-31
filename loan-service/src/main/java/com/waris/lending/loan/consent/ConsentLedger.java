package com.waris.lending.loan.consent;

import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.waris.lending.platform.web.DomainException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Append-only consent history. The newest event for a purpose is the current state. */
@Component
@RequiredArgsConstructor
public class ConsentLedger {

    private final ConsentEventRepository events;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public ConsentEvent record(UUID applicationId, String subjectId, ConsentPurpose purpose, ConsentAction action,
            String noticeVersion) {
        return events.save(
                new ConsentEvent(applicationId, subjectId, purpose, action, noticeVersion, clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<ConsentEvent> history(UUID applicationId) {
        return events.findByApplicationIdOrderById(applicationId);
    }

    /** Fails unless every required consent is currently granted. */
    @Transactional(readOnly = true)
    public void requireActive(UUID applicationId) {
        requireActive(applicationId, ConsentPurpose.required());
    }

    @Transactional(readOnly = true)
    public boolean isActive(UUID applicationId, ConsentPurpose purpose) {
        return missing(applicationId, EnumSet.of(purpose)).isEmpty();
    }

    @Transactional(readOnly = true)
    public void requireActive(UUID applicationId, Set<ConsentPurpose> needed) {
        Set<ConsentPurpose> missing = missing(applicationId, needed);
        if (!missing.isEmpty()) {
            throw DomainException.consentRequired("The applicant has not given permission for: "
                    + missing.stream().map(ConsentPurpose::description).collect(Collectors.joining(", ")));
        }
    }

    private Set<ConsentPurpose> missing(UUID applicationId, Set<ConsentPurpose> needed) {
        Set<ConsentPurpose> missing = EnumSet.copyOf(needed);
        for (ConsentEvent event : history(applicationId)) {
            if (event.getAction() == ConsentAction.GRANTED) {
                missing.remove(event.getPurpose());
            } else if (needed.contains(event.getPurpose())) {
                missing.add(event.getPurpose());
            }
        }
        return missing;
    }

}
