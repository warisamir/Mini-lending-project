package com.waris.lending.loan.decision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.waris.lending.platform.test.IntegrationTest;
import com.waris.lending.loan.application.ApplicationDetails;
import com.waris.lending.loan.application.ApplicationStatus;
import com.waris.lending.loan.application.BusinessType;
import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.consent.ConsentAction;
import com.waris.lending.loan.consent.ConsentPurpose;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** What must hold even when application code is wrong or two people act at the same moment. */
class DecisionSafetyTest extends IntegrationTest {

    private final Actor applicant = new Actor("applicant-" + UUID.randomUUID(), Set.of(Role.APPLICANT));
    private final Actor analyst = new Actor("analyst", Set.of(Role.ANALYST));
    private final Actor approver = new Actor("approver", Set.of(Role.APPROVER));

    @Autowired
    private LoanApplicationService applications;
    @Autowired
    private DecisionService decisions;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID id;
    private DecisionProposal proposal;

    @BeforeEach
    void proposedApproval() {
        id = applications.create(applicant, new ApplicationDetails("Patel Foods", BusinessType.LLP,
                new BigDecimal("250000"), 6, "Stock", LocalDate.of(2015, 1, 1), new BigDecimal("5000000"))).getId();
        applications.recordConsent(applicant, id, ConsentPurpose.APPLICATION_PROCESSING, ConsentAction.GRANTED, "1");
        applications.recordConsent(applicant, id, ConsentPurpose.CREDIT_BUREAU_CHECK, ConsentAction.GRANTED, "1");
        applications.submit(applicant, id);
        decisions.startReview(analyst, id);
        proposal = decisions.propose(analyst, id, DecisionOutcome.APPROVE, "Good cash flow");
    }

    @Test
    void consentWithdrawnDuringAnApprovalStopsIt() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            decisions.review(approver, id, proposal.getId(), ReviewVerdict.CONFIRM, "Fine");
            CompletableFuture.runAsync(() -> applications.recordConsent(applicant, id,
                    ConsentPurpose.CREDIT_BUREAU_CHECK, ConsentAction.REVOKED, "1")).join();
        })).isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(applications.get(applicant, id).getStatus()).isEqualTo(ApplicationStatus.DECISION_PROPOSED);
        assertThat(count("decision_review", "true")).isZero();
        assertThat(count("audit_event", "action = 'DECISION_CONFIRMED'")).isZero();
        assertThat(count("audit_event", "action = 'CONSENT_REVOKED'")).isEqualTo(1);
    }

    @Test
    void theDatabaseRefusesASelfReview() {
        String insert = """
                INSERT INTO decision_review (proposal_id, application_id, proposed_by, verdict, reason, reviewed_by,
                    reviewed_at) VALUES (?, ?, ?, 'CONFIRM', 'x', 'analyst', now())""";
        assertThatThrownBy(() -> jdbc.update(insert, proposal.getId(), id, "analyst"))
                .hasMessageContaining("chk_decision_review_two_people");
        assertThatThrownBy(() -> jdbc.update(insert, proposal.getId(), id, "someone-else"))
                .hasMessageContaining("fk_decision_review_proposal");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE audit_event SET actor_id = 'x'",
            "DELETE FROM audit_event",
            "UPDATE consent_event SET action = 'GRANTED'",
            "DELETE FROM consent_event",
            "UPDATE decision_proposal SET outcome = 'REJECT'",
            "DELETE FROM decision_proposal",
            "UPDATE decision_review SET verdict = 'CONFIRM'",
            "DELETE FROM decision_review",
            "UPDATE loan_application SET applicant_id = 'x'",
            "DELETE FROM loan_application",
            "UPDATE eligibility_check SET eligible = true",
            "UPDATE loan_offer SET apr = 1",
            "UPDATE ledger_entry SET debit = 1",
            "DELETE FROM ledger_entry",
            "DELETE FROM ledger_transaction",
            "ALTER TABLE ledger_entry DISABLE TRIGGER ALL",
            "SELECT * FROM flyway_schema_history" })
    void theDatabaseRefusesToRewriteHistory(String statement) {
        assertThatThrownBy(() -> jdbc.execute(statement)).rootCause().message().containsAnyOf("permission denied", "must be owner");
    }

    private int count(String table, String condition) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE application_id = ? AND " + condition,
                Integer.class, id);
    }

}
