package com.waris.lending.payment;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.waris.lending.platform.event.PaymentKind;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
class PaymentStore {

    private static final String SELECT = """
            SELECT id, kind, loan_id, borrower_id, idempotency_key, amount, status, created_at FROM payment
            """;

    private final JdbcClient jdbc;
    private final Clock clock;

    void addLoanAccount(UUID loanId, String borrowerId) {
        jdbc.sql("INSERT INTO loan_account (loan_id, borrower_id) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(loanId, borrowerId).update();
    }

    /** False if the key, or the loan's single payout, is already taken. Waits for a simultaneous insert to finish. */
    boolean add(UUID id, PaymentKind kind, UUID loanId, String borrowerId, String key, BigDecimal amount) {
        return jdbc.sql("""
                INSERT INTO payment (id, kind, loan_id, borrower_id, idempotency_key, amount, created_at, updated_at)
                VALUES (:id, :kind, :loan, :borrower, :key, :amount, :now, :now) ON CONFLICT DO NOTHING""")
                .param("id", id).param("kind", kind.name()).param("loan", loanId).param("borrower", borrowerId)
                .param("key", key).param("amount", amount).param("now", now()).update() == 1;
    }

    Optional<Payment> find(UUID id) {
        return jdbc.sql(SELECT + "WHERE id = ?").param(id).query(PaymentStore::read).optional();
    }

    Optional<Payment> findByKey(PaymentKind kind, String borrowerId, String key) {
        return jdbc.sql(SELECT + "WHERE kind = ? AND borrower_id = ? AND idempotency_key = ?")
                .params(kind.name(), borrowerId, key).query(PaymentStore::read).optional();
    }

    boolean isPaidOut(UUID loanId, String borrowerId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT FROM payment
                WHERE loan_id = ? AND borrower_id = ? AND kind = 'PAYOUT' AND status = 'SUCCEEDED')""")
                .params(loanId, borrowerId).query(Boolean.class).single();
    }

    /** True for exactly one caller, however many try the same move at once. */
    boolean move(UUID id, PaymentStatus from, PaymentStatus to, String failureReason) {
        if (!from.canMoveTo(to)) {
            throw new IllegalStateException("A payment cannot go from " + from + " to " + to);
        }
        return jdbc.sql("""
                UPDATE payment SET status = ?, failure_reason = ?, updated_at = ? WHERE id = ? AND status = ?""")
                .params(to.name(), failureReason, now(), id, from.name()).update() == 1;
    }

    /** Least recently checked first, so one stuck payment cannot starve the others. */
    List<Payment> unfinished(PaymentStatus status, Duration untouchedFor, int limit) {
        return jdbc.sql(SELECT + "WHERE status = ? AND updated_at <= ? ORDER BY updated_at LIMIT ?")
                .params(status.name(), Timestamp.from(clock.instant().minus(untouchedFor)), limit)
                .query(PaymentStore::read).list();
    }

    void markChecked(UUID id) {
        jdbc.sql("UPDATE payment SET updated_at = ? WHERE id = ? AND status = 'PENDING'").params(now(), id).update();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

    private static Payment read(ResultSet row, int number) throws SQLException {
        return new Payment(row.getObject("id", UUID.class), PaymentKind.valueOf(row.getString("kind")),
                row.getObject("loan_id", UUID.class), row.getString("borrower_id"), row.getString("idempotency_key"),
                row.getBigDecimal("amount"), PaymentStatus.valueOf(row.getString("status")),
                row.getTimestamp("created_at").toInstant());
    }

}
