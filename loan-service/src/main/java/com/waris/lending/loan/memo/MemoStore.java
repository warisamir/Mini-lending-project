package com.waris.lending.loan.memo;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.waris.lending.loan.shared.Fact;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Only adds and reads: a memo is never changed. */
@Repository
@RequiredArgsConstructor
class MemoStore {

    record Memo(MemoAgent.Output text, List<Fact> facts, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;

    void add(UUID applicationId, long runId, List<Fact> facts, MemoAgent.Output memo, String requestedBy) {
        jdbc.sql("""
                INSERT INTO credit_memo (application_id, agent_run_id, facts, memo, requested_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?)""")
                .params(applicationId, runId, json.writeValueAsString(facts), json.writeValueAsString(memo),
                        requestedBy, Timestamp.from(clock.instant()))
                .update();
    }

    Optional<Memo> latest(UUID applicationId) {
        return jdbc.sql("""
                SELECT memo, facts, created_at FROM credit_memo WHERE application_id = ? ORDER BY id DESC LIMIT 1""")
                .param(applicationId)
                .query((row, number) -> new Memo(json.readValue(row.getString(1), MemoAgent.Output.class),
                        json.readValue(row.getString(2), new TypeReference<List<Fact>>() {
                        }), row.getTimestamp(3).toInstant()))
                .optional();
    }

}
