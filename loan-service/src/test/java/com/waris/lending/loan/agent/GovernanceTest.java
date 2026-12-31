package com.waris.lending.loan.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.waris.lending.loan.agent.AgentStore.Outcome;
import com.waris.lending.loan.agent.GovernanceReport.Finding;
import com.waris.lending.loan.agent.GovernanceReport.Kind;
import com.waris.lending.platform.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** Plants one problem at a time in the records. Each test has an agent of its own, because the records stay. */
@Import(GovernanceTest.Agents.class)
class GovernanceTest extends IntegrationTest {

    private static final String GOOD = answer("LOW", "\"s1\"");
    private static final String NOTHING_FOUND = answer("NOT_FOUND", "");
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);

    @TestConfiguration(proxyBeanMethods = false)
    static class Agents {

        @Bean
        Agent<?, ?> healthy() {
            return sample(AgentId.BORROWER_SUPPORT);
        }

        @Bean
        Agent<?, ?> withoutCitations() {
            return sample(AgentId.SERVICING);
        }

        @Bean
        Agent<?, ?> findingNothing() {
            return sample(AgentId.BUSINESS_VERIFICATION);
        }

    }

    @Autowired
    private GovernanceCheck check;
    @Autowired
    private GovernanceTimer timer;
    @Autowired
    private GovernanceStore store;
    @Autowired
    private AgentStore agents;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aHealthyAgentGivesNoFindings() {
        long version = released(AgentId.BORROWER_SUPPORT, DAY.multipliedBy(60));
        runs(25, AgentId.BORROWER_SUPPORT, version, Outcome.ACCEPTED, GOOD, 900, DAY.multipliedBy(10));
        runs(25, AgentId.BORROWER_SUPPORT, version, Outcome.ACCEPTED, GOOD, 1100, HOUR);
        assertThat(findings(AgentId.BORROWER_SUPPORT)).isEmpty();
    }

    @Test
    void runsOfAVersionThatWasNotReleasedAreFound() {
        AgentId agent = AgentId.FRAUD_SIGNALS;
        long version = agents.register(sample(agent));
        long neverEvaluated = run(agent, version, Outcome.ACCEPTED, GOOD, 10, HOUR.multipliedBy(5));
        long card = scorecard(version, true, HOUR.multipliedBy(4));
        long notApproved = run(agent, version, Outcome.INVALID_OUTPUT, "x", 10, HOUR.multipliedBy(3));
        approve(version, card, HOUR.multipliedBy(2));
        long fine = run(agent, version, Outcome.ACCEPTED, GOOD, 10, Duration.ofMinutes(90));
        scorecard(version, false, HOUR);
        long failedLater = run(agent, version, Outcome.ACCEPTED, GOOD, 10, Duration.ofMinutes(30));

        assertThat(findings(agent)).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.UNAPPROVED_VERSION);
            assertThat(finding.detail()).isEqualTo("3 live runs, with the ids %d, %d, %d".formatted(neverEvaluated,
                    notApproved, failedLater)).doesNotContain(String.valueOf(fine));
        });
    }

    @Test
    void runsWhileSwitchedOffAreFoundButNotOnesThatWereEnding() {
        AgentId agent = AgentId.INTAKE;
        long version = released(agent, DAY);
        switched(agent, false, HOUR);
        run(agent, version, Outcome.ACCEPTED, GOOD, 10, HOUR.minusMinutes(2));
        long forbidden = run(agent, version, Outcome.ACCEPTED, GOOD, 10, HOUR.minusMinutes(30));
        switched(agent, true, Duration.ofMinutes(20));
        run(agent, version, Outcome.ACCEPTED, GOOD, 10, Duration.ofMinutes(10));

        assertThat(findings(agent))
                .containsExactly(new Finding(Kind.RAN_WHILE_OFF, agent, "1 live runs, with the ids " + forbidden));
    }

    @Test
    void acceptedAnswersWithoutACitationAndOldEvaluationsAreFound() {
        AgentId agent = AgentId.SERVICING;
        long version = released(agent, DAY.multipliedBy(100));
        run(agent, version, Outcome.ACCEPTED, GOOD, 10, HOUR);
        run(agent, version, Outcome.ACCEPTED, NOTHING_FOUND, 10, HOUR);
        long bad = run(agent, version, Outcome.ACCEPTED, answer("LOW", ""), 10, HOUR);

        assertThat(findings(agent)).extracting(Finding::kind)
                .containsExactly(Kind.MISSING_CITATION, Kind.OLD_EVALUATION);
        assertThat(findings(agent).get(0).detail()).isEqualTo("1 live runs, with the ids " + bad);
    }

    @Test
    void moreUnusableAnswersThanBeforeAreFound() {
        AgentId agent = AgentId.COMPLIANCE_REVIEW;
        long version = released(agent, DAY.multipliedBy(60));
        runs(25, agent, version, Outcome.ACCEPTED, GOOD, 10, DAY.multipliedBy(10));
        runs(15, agent, version, Outcome.ACCEPTED, GOOD, 10, HOUR);
        runs(10, agent, version, Outcome.INVALID_OUTPUT, "nonsense", 10, HOUR);
        assertThat(findings(agent))
                .containsExactly(new Finding(Kind.DRIFT, agent, "Unusable answers went from 0% to 40%"));
    }

    /** The answers pass every check, so only the comparison with earlier runs shows the change. */
    @Test
    void anAgentThatStopsFindingThingsAndGetsSlowIsFound() {
        AgentId agent = AgentId.BUSINESS_VERIFICATION;
        long version = released(agent, DAY.multipliedBy(60));
        runs(25, agent, version, Outcome.ACCEPTED, GOOD, 500, DAY.multipliedBy(10));
        runs(20, agent, version, Outcome.ACCEPTED, NOTHING_FOUND, 4000, HOUR);
        assertThat(findings(agent)).containsExactly(
                new Finding(Kind.DRIFT, agent, "Answers that found nothing went from 0% to 100%"),
                new Finding(Kind.DRIFT, agent, "An answer took 4.0 s on average, before 0.5 s"));
    }

    @Test
    void manyReturnedProposalsAfterAMemoAreFound() {
        UUID application = application();
        long version = agents.register(sample(AgentId.CREDIT_MEMO));
        approve(version, scorecard(version, true, DAY), DAY);
        jdbc.update("""
                INSERT INTO agent_run (agent, agent_version_id, application_id, purpose, outcome, input_hash, output,
                    problems, tokens, latency_ms, created_at)
                VALUES ('CREDIT_MEMO', ?, ?, 'LIVE', 'ACCEPTED', repeat('0', 64), '{}', '', 1, 10, ?)""", version,
                application, ago(HOUR));
        for (int i = 0; i < 20; i++) {
            Long proposal = jdbc.queryForObject("""
                    INSERT INTO decision_proposal (application_id, outcome, reason, proposed_by, proposed_at)
                    VALUES (?, 'APPROVE', 'Fine', 'bilal', ?) RETURNING id""", Long.class, application,
                    ago(Duration.ofMinutes(30)));
            jdbc.update("""
                    INSERT INTO decision_review (proposal_id, application_id, proposed_by, verdict, reason,
                        reviewed_by, reviewed_at) VALUES (?, ?, 'bilal', ?, 'Looked at it', 'chitra', ?)""", proposal,
                    application, i < 8 ? "RETURN" : "CONFIRM", ago(Duration.ofMinutes(20)));
        }
        assertThat(findings(AgentId.CREDIT_MEMO)).containsExactly(new Finding(Kind.MANY_RETURNS, AgentId.CREDIT_MEMO,
                "The second person returned 8 of 20 proposals for applications with an AI memo"));
    }

    @Test
    void onlyTheAiOwnerMakesAndReadsReports() {
        String path = "/api/v1/governance/reports";
        String analyst = IDENTITY.token("bilal", "ANALYST", "APPROVER");
        assertThat(post(analyst, path, null).status()).isEqualTo(403);
        assertThat(get(analyst, path + "/latest").status()).isEqualTo(403);

        long version = agents.register(sample(AgentId.CASH_FLOW));
        run(AgentId.CASH_FLOW, version, Outcome.ACCEPTED, GOOD, 10, HOUR);
        String owner = IDENTITY.token("owner", "AI_OWNER");
        Response report = post(owner, path, null);
        assertThat(report.status()).as(report.body()).isEqualTo(201);
        assertThat(report.<List<String>>read(
                "$.findings[?(@.agent=='CASH_FLOW' && @.kind=='UNAPPROVED_VERSION')].recommendation")).singleElement()
                .asString().contains("Switch the agent off");
        assertThat(get(owner, path + "/latest").body()).isEqualTo(report.body());
    }

    @Test
    void theTimerMakesOneReportADay() {
        check.run("test");
        long newest = store.latest().orElseThrow().id();
        timer.runIfDue();
        assertThat(store.latest().orElseThrow().id()).isEqualTo(newest);
    }

    @ParameterizedTest
    @ValueSource(strings = { "UPDATE governance_finding SET detail = ''", "DELETE FROM governance_finding",
            "UPDATE governance_report SET runs = 0", "DELETE FROM governance_report" })
    void aReportCannotBeRewritten(String statement) {
        assertThatThrownBy(() -> jdbc.update(statement)).rootCause().hasMessageContaining("permission denied");
    }

    private List<Finding> findings(AgentId agent) {
        return check.run("test").findings().stream().filter(finding -> finding.agent() == agent).toList();
    }

    private static SampleAgent sample(AgentId id) {
        return new SampleAgent(id, "1", "Governance test");
    }

    private static String answer(String risk, String citations) {
        return "{\"risk\": \"%s\", \"summary\": \"x\", \"citations\": [%s]}".formatted(risk, citations);
    }

    private long released(AgentId agent, Duration age) {
        long version = agents.register(sample(agent));
        approve(version, scorecard(version, true, age), age);
        return version;
    }

    private long scorecard(long version, boolean passed, Duration age) {
        return jdbc.queryForObject("""
                INSERT INTO agent_scorecard (agent_version_id, test_set_hash, passed, pass_rates, failures, started_by,
                    created_at) VALUES (?, repeat('0', 64), ?, '{}', '[]', 'owner', ?) RETURNING id""", Long.class,
                version, passed, ago(age));
    }

    private void approve(long version, long scorecard, Duration age) {
        jdbc.update("""
                INSERT INTO agent_approval (agent_version_id, scorecard_id, approved_by, approved_at)
                VALUES (?, ?, 'owner', ?)""", version, scorecard, ago(age));
    }

    private void switched(AgentId agent, boolean on, Duration age) {
        jdbc.update("INSERT INTO agent_switch (agent, enabled, reason, changed_by, changed_at) VALUES (?, ?, 'x', 'x', ?)",
                agent.name(), on, ago(age));
    }

    private void runs(int count, AgentId agent, long version, Outcome outcome, String output, long latency,
            Duration age) {
        for (int i = 0; i < count; i++) {
            run(agent, version, outcome, output, latency, age);
        }
    }

    private long run(AgentId agent, long version, Outcome outcome, String output, long latency, Duration age) {
        return jdbc.queryForObject("""
                INSERT INTO agent_run (agent, agent_version_id, purpose, outcome, input_hash, output, problems, tokens,
                    latency_ms, created_at)
                VALUES (?, ?, 'LIVE', ?, repeat('0', 64), ?, '', 1, ?, ?) RETURNING id""", Long.class, agent.name(),
                version, outcome.name(), output, latency, ago(age));
    }

    private UUID application() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO loan_application (id, applicant_id, business_name, business_type, requested_amount,
                    tenor_months, purpose, status, version, created_at, updated_at, operating_since, annual_turnover)
                VALUES (?, 'asha', 'Test', 'LLP', 500000, 12, 'Stock', 'IN_REVIEW', 0, now(), now(), '2018-04-01',
                    6000000)""", id);
        return id;
    }

    private static Timestamp ago(Duration age) {
        return Timestamp.from(Instant.now().minus(age));
    }

}
