package com.waris.lending.loan.check;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.waris.lending.loan.check.ReviewChecks.Findings;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** Only adds and reads, so it stays visible what the staff knew when they decided. */
@Repository
@RequiredArgsConstructor
class CheckStore {

    /** Either the words of the cash flow agent, or the reason why there are none. */
    record Analysis(Long runId, CashFlowAgent.Output words, String missingBecause) {
    }

    record Saved(Findings findings, CashFlowAgent.Output analysis, String noAnalysis, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;

    void add(UUID applicationId, Findings findings, Analysis analysis, String requestedBy) {
        jdbc.sql("""
                INSERT INTO review_check (application_id, findings, agent_run_id, analysis, no_analysis, requested_by,
                    created_at)
                VALUES (:application, :findings, :run, :analysis, :reason, :by, :now)""")
                .param("application", applicationId).param("findings", json.writeValueAsString(findings))
                .param("run", analysis.runId())
                .param("analysis", analysis.words() == null ? null : json.writeValueAsString(analysis.words()))
                .param("reason", analysis.missingBecause()).param("by", requestedBy)
                .param("now", Timestamp.from(clock.instant())).update();
    }

    Optional<Saved> latest(UUID applicationId) {
        return jdbc.sql("""
                SELECT findings, analysis, no_analysis, created_at FROM review_check WHERE application_id = ?
                ORDER BY id DESC LIMIT 1""").param(applicationId)
                .query((row, number) -> new Saved(json.readValue(row.getString(1), Findings.class),
                        row.getString(2) == null ? null : json.readValue(row.getString(2), CashFlowAgent.Output.class),
                        row.getString(3), row.getTimestamp(4).toInstant()))
                .optional();
    }

}
