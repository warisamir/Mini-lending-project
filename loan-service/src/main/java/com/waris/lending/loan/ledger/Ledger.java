package com.waris.lending.loan.ledger;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Double-entry ledger. Entries are never changed: a mistake is corrected with a new, opposite transaction. */
@Component
@RequiredArgsConstructor
public class Ledger {

    private final JdbcClient jdbc;
    private final Clock clock;

    /**
     * Books one balanced transaction in the caller's database transaction. Returns false, and books nothing, if this
     * reference is already booked. The database checks the balance again at commit.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean post(UUID loanId, String kind, String reference, List<Posting> postings) {
        BigDecimal difference = postings.stream().map(posting -> posting.debit().subtract(posting.credit()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (difference.signum() != 0) {
            throw new IllegalArgumentException("Ledger transaction " + reference + " does not balance");
        }
        var transactionId = jdbc.sql("""
                INSERT INTO ledger_transaction (loan_id, kind, reference, booked_at) VALUES (?, ?, ?, ?)
                ON CONFLICT (reference) DO NOTHING RETURNING id""")
                .params(loanId, kind, reference, Timestamp.from(clock.instant())).query(Long.class).optional();
        if (transactionId.isEmpty()) {
            return false;
        }
        for (Posting posting : postings) {
            if (!posting.isZero()) {
                jdbc.sql("INSERT INTO ledger_entry (transaction_id, account, debit, credit) VALUES (?, ?, ?, ?)")
                        .params(transactionId.get(), posting.account().name(), posting.debit(), posting.credit())
                        .update();
            }
        }
        return true;
    }

    /** Every transaction of a loan, newest first. */
    @Transactional(readOnly = true)
    public List<Booking> bookings(UUID loanId) {
        Map<Long, Booking> bookings = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT t.id, t.kind, t.reference, t.booked_at, e.account, e.debit - e.credit AS change
                FROM ledger_transaction t JOIN ledger_entry e ON e.transaction_id = t.id
                WHERE t.loan_id = ? ORDER BY t.id DESC, e.id""")
                .param(loanId).query(row -> {
                    long id = row.getLong("id");
                    Booking booking = bookings.get(id);
                    if (booking == null) {
                        booking = new Booking(id, row.getString("kind"), row.getString("reference"),
                                row.getTimestamp("booked_at").toInstant(), new EnumMap<>(Account.class));
                        bookings.put(id, booking);
                    }
                    booking.changes().merge(Account.valueOf(row.getString("account")), row.getBigDecimal("change"),
                            BigDecimal::add);
                });
        return List.copyOf(bookings.values());
    }

    /** Debits minus credits. */
    @Transactional(readOnly = true)
    public BigDecimal balance(UUID loanId, Account account) {
        return jdbc.sql("""
                SELECT coalesce(sum(e.debit - e.credit), 0) FROM ledger_entry e
                JOIN ledger_transaction t ON t.id = e.transaction_id WHERE t.loan_id = ? AND e.account = ?""")
                .params(loanId, account.name()).query(BigDecimal.class).single();
    }

}
