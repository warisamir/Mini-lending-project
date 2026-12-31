package com.waris.lending.loan.agent;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import com.waris.lending.loan.agent.AgentStore.Outcome;
import com.waris.lending.loan.agent.GovernanceReport.Finding;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Reads the records of all agents and adds reports. It has no way to change an agent. */
@Repository
@RequiredArgsConstructor
class GovernanceStore {

    /** What was true when the run started. */
    record LiveRun(long id, AgentId agent, long versionId, Outcome outcome, String output, long latencyMs,
            Instant createdAt, boolean released, boolean switchedOff) {
    }

    record Reviews(int total, int returned) {
    }

    record Header(long id, Instant periodStart, Instant periodEnd, int runs, int unreadAnswers,
            String startedBy) {
    }

    private static final int FETCH_SIZE = 200;

    private final JdbcClient jdbc;

    /**
     * Every live run since then, oldest first. A run that was already on its way when the agent was stopped is allowed
     * five minutes to end.
     */
    @Transactional(readOnly = true)
    public void forEachLiveRun(Instant since, Consumer<LiveRun> action) {
        try (Stream<LiveRun> runs = jdbc.sql("""
                SELECT r.id, r.agent, r.agent_version_id AS version_id, r.outcome, r.output, r.latency_ms, r.created_at,
                    EXISTS (SELECT FROM agent_approval a
                        WHERE a.agent_version_id = r.agent_version_id AND a.approved_at <= r.started_at)
                    AND coalesce((SELECT s.passed OR s.created_at > r.started_at - INTERVAL '5 minutes'
                        FROM agent_scorecard s
                        WHERE s.agent_version_id = r.agent_version_id AND s.created_at <= r.started_at
                        ORDER BY s.id DESC LIMIT 1), FALSE) AS released,
                    coalesce((SELECT NOT w.enabled AND w.changed_at <= r.started_at - INTERVAL '5 minutes'
                        FROM agent_switch w WHERE w.agent = r.agent AND w.changed_at <= r.started_at
                        ORDER BY w.id DESC LIMIT 1), FALSE) AS switched_off
                FROM (SELECT *, created_at - latency_ms * INTERVAL '1 millisecond' AS started_at FROM agent_run
                    WHERE purpose = 'LIVE' AND created_at >= ?) r
                ORDER BY r.id""").withFetchSize(FETCH_SIZE).param(Timestamp.from(since)).query(LiveRun.class)
                .stream()) {
            runs.forEach(action);
        }
    }

    /** Second-person reviews of proposals for applications that already had an AI memo. */
    Reviews reviewsWithMemo(Instant since) {
        return jdbc.sql("""
                SELECT count(*) AS total, count(*) FILTER (WHERE d.verdict = 'RETURN') AS returned
                FROM decision_review d JOIN decision_proposal p ON p.id = d.proposal_id
                WHERE d.reviewed_at >= ? AND EXISTS (SELECT FROM agent_run r WHERE r.application_id = d.application_id
                    AND r.agent = 'CREDIT_MEMO' AND r.purpose = 'LIVE' AND r.outcome = 'ACCEPTED'
                    AND r.created_at <= p.proposed_at)""").param(Timestamp.from(since)).query(Reviews.class).single();
    }

    @Transactional
    public GovernanceReport add(Instant start, Instant end, int runs, int unreadAnswers, String startedBy,
            List<Finding> findings) {
        long id = jdbc.sql("""
                INSERT INTO governance_report (period_start, period_end, runs, unread_answers, started_by)
                VALUES (?, ?, ?, ?, ?) RETURNING id""")
                .params(Timestamp.from(start), Timestamp.from(end), runs, unreadAnswers, startedBy).query(Long.class)
                .single();
        for (Finding finding : findings) {
            jdbc.sql("INSERT INTO governance_finding (report_id, kind, agent, detail) VALUES (?, ?, ?, ?)")
                    .params(id, finding.kind().name(), finding.agent().name(), finding.detail()).update();
        }
        return new GovernanceReport(id, start, end, runs, unreadAnswers, startedBy, findings);
    }

    Optional<GovernanceReport> latest() {
        return jdbc.sql("SELECT * FROM governance_report ORDER BY id DESC LIMIT 1").query(Header.class).optional()
                .map(head -> new GovernanceReport(head.id(), head.periodStart(), head.periodEnd(), head.runs(),
                        head.unreadAnswers(), head.startedBy(),
                        jdbc.sql("SELECT kind, agent, detail FROM governance_finding WHERE report_id = ? ORDER BY id")
                                .param(head.id()).query(Finding.class).list()));
    }

}
