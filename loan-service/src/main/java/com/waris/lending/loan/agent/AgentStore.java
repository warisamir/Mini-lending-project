package com.waris.lending.loan.agent;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Only adds and reads: nothing here can be changed or removed. */
@Repository
@RequiredArgsConstructor
class AgentStore {

    enum Purpose {
        LIVE,
        EVAL
    }

    enum Outcome {
        ACCEPTED,
        INVALID_OUTPUT,
        PROVIDER_ERROR
    }

    record Scorecard(long id, long agentVersionId, String testSetHash, boolean passed, String passRates,
            String failures, Instant createdAt) {
    }

    record Run(AgentId agent, long versionId, UUID applicationId, Purpose purpose, Outcome outcome, String inputHash,
            String output, String problems, int tokens, long latencyMs) {
    }

    record Switch(boolean enabled, String reason, Instant changedAt) {
    }

    private static final String SCORECARD = """
            SELECT s.id, s.agent_version_id, s.test_set_hash, s.passed, s.pass_rates, s.failures, s.created_at
            FROM agent_scorecard s
            """;

    private final JdbcClient jdbc;
    private final Clock clock;

    long register(Agent<?, ?> agent) {
        jdbc.sql("""
                INSERT INTO agent_version (agent, version, model, fingerprint, registered_at) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (agent, fingerprint) DO NOTHING""")
                .params(agent.id().name(), agent.version(), agent.model(), Prompt.fingerprint(agent), now()).update();
        return findVersion(agent).orElseThrow();
    }

    Optional<Long> findVersion(Agent<?, ?> agent) {
        return jdbc.sql("SELECT id FROM agent_version WHERE agent = ? AND fingerprint = ?")
                .params(agent.id().name(), Prompt.fingerprint(agent)).query(Long.class).optional();
    }

    Scorecard addScorecard(long versionId, String testSetHash, boolean passed, String passRates, String failures,
            String startedBy) {
        long id = jdbc.sql("""
                INSERT INTO agent_scorecard (agent_version_id, test_set_hash, passed, pass_rates, failures, started_by,
                    created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(versionId, testSetHash, passed, passRates, failures, startedBy, now()).query(Long.class)
                .single();
        return findScorecard(id).orElseThrow();
    }

    Optional<Scorecard> findScorecard(long id) {
        return jdbc.sql(SCORECARD + "WHERE s.id = ?").param(id).query(Scorecard.class).optional();
    }

    Optional<Scorecard> latestScorecard(long versionId) {
        return jdbc.sql(SCORECARD + "WHERE s.agent_version_id = ? ORDER BY s.id DESC LIMIT 1").param(versionId)
                .query(Scorecard.class).optional();
    }

    /** The scorecard behind the agent's newest release. */
    Optional<Scorecard> releasedScorecard(AgentId agent) {
        return jdbc.sql(SCORECARD + """
                JOIN agent_approval a ON a.scorecard_id = s.id JOIN agent_version v ON v.id = s.agent_version_id
                WHERE v.agent = ? ORDER BY a.id DESC LIMIT 1""").param(agent.name()).query(Scorecard.class)
                .optional();
    }

    void approve(Scorecard scorecard, String approver) {
        jdbc.sql("""
                INSERT INTO agent_approval (agent_version_id, scorecard_id, approved_by, approved_at)
                VALUES (?, ?, ?, ?) ON CONFLICT (scorecard_id) DO NOTHING""")
                .params(scorecard.agentVersionId(), scorecard.id(), approver, now()).update();
    }

    boolean isApproved(long versionId) {
        return jdbc.sql("SELECT EXISTS (SELECT FROM agent_approval WHERE agent_version_id = ?)").param(versionId)
                .query(Boolean.class).single();
    }

    void addSwitch(AgentId agent, boolean enabled, String reason, String changedBy) {
        jdbc.sql("INSERT INTO agent_switch (agent, enabled, reason, changed_by, changed_at) VALUES (?, ?, ?, ?, ?)")
                .params(agent.name(), enabled, reason, changedBy, now()).update();
    }

    Optional<Switch> latestSwitch(AgentId agent) {
        return jdbc.sql("SELECT enabled, reason, changed_at FROM agent_switch WHERE agent = ? ORDER BY id DESC LIMIT 1")
                .param(agent.name()).query(Switch.class).optional();
    }

    long addRun(Run run) {
        return jdbc.sql("""
                INSERT INTO agent_run (agent, agent_version_id, application_id, purpose, outcome, input_hash, output,
                    problems, tokens, latency_ms, created_at)
                VALUES (:agent, :version, :application, :purpose, :outcome, :inputHash, :output, :problems, :tokens,
                    :latency, :now)
                RETURNING id""")
                .param("agent", run.agent().name()).param("version", run.versionId())
                .param("application", run.applicationId()).param("purpose", run.purpose().name())
                .param("outcome", run.outcome().name()).param("inputHash", run.inputHash())
                .param("output", run.output()).param("problems", run.problems()).param("tokens", run.tokens())
                .param("latency", run.latencyMs()).param("now", now()).query(Long.class).single();
    }

    long tokensSince(Instant start) {
        return jdbc.sql("SELECT coalesce(sum(tokens), 0) FROM agent_run WHERE created_at >= ?")
                .param(Timestamp.from(start)).query(Long.class).single();
    }

    /** Outcomes of the newest live runs since the agent was last switched on. */
    List<Outcome> recentOutcomes(AgentId agent, int limit) {
        Instant since = latestSwitch(agent).map(Switch::changedAt).orElse(Instant.EPOCH);
        return jdbc.sql("""
                SELECT outcome FROM agent_run WHERE agent = ? AND purpose = 'LIVE' AND created_at >= ?
                ORDER BY id DESC LIMIT ?""")
                .params(agent.name(), Timestamp.from(since), limit).query(String.class).list().stream()
                .map(Outcome::valueOf).toList();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

}
