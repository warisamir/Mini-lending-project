package com.waris.lending.loan.ledger;

import static com.waris.lending.loan.ledger.Account.BANK;
import static com.waris.lending.loan.ledger.Account.FEE_INCOME;
import static com.waris.lending.loan.ledger.Account.LOAN_PRINCIPAL;
import static com.waris.lending.loan.ledger.Account.TAX_PAYABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import com.waris.lending.platform.test.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class LedgerTest extends IntegrationTest {

    private static final List<Posting> DISBURSEMENT = List.of(
            Posting.debit(LOAN_PRINCIPAL, new BigDecimal("100000.00")),
            Posting.credit(BANK, new BigDecimal("97640.00")),
            Posting.credit(FEE_INCOME, new BigDecimal("2000.00")),
            Posting.credit(TAX_PAYABLE, new BigDecimal("360.00")));

    @Autowired
    private Ledger ledger;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID loanId;

    /** The ledger needs only a loan row, so this skips the application flow. */
    @BeforeEach
    void loan() {
        UUID application = UUID.randomUUID();
        loanId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO loan_application (id, applicant_id, business_name, business_type, requested_amount,
                    tenor_months, purpose, operating_since, annual_turnover, status, version, created_at, updated_at)
                VALUES (?, 'ledger-test', 'Test', 'LLP', 100000, 12, 'x', '2015-01-01', 5000000, 'APPROVED', 0,
                    now(), now())""", application);
        Long offer = jdbc.queryForObject("""
                INSERT INTO loan_offer (application_id, policy_version, principal, annual_rate, tenor_months,
                    processing_fee, fee_tax, net_disbursed, instalment, total_interest, apr, cooling_off_days,
                    created_at, expires_at)
                VALUES (?, 'test', 100000, 18, 12, 2000, 360, 97640, 9168, 10016, 22.63, 3, now(), now())
                RETURNING id""", Long.class, application);
        jdbc.update("""
                INSERT INTO loan (id, application_id, offer_id, borrower_id, status, version, accepted_at, payout_id)
                VALUES (?, ?, ?, 'ledger-test', 'AWAITING_DISBURSEMENT', 0, now(), gen_random_uuid())""", loanId, application, offer);
    }

    @Test
    void booksABalancedTransaction() {
        assertThat(post("d-" + loanId)).isTrue();
        assertThat(ledger.balance(loanId, LOAN_PRINCIPAL)).isEqualByComparingTo("100000");
        assertThat(ledger.balance(loanId, BANK)).isEqualByComparingTo("-97640");
    }

    @Test
    void booksTheSameEventOnceUnderConcurrency() {
        var results = IntStream.range(0, 8)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> post("d-" + loanId))).toList()
                .stream().map(CompletableFuture::join).toList();
        assertThat(results).containsOnlyOnce(true);
        assertThat(ledger.balance(loanId, LOAN_PRINCIPAL)).isEqualByComparingTo("100000");
    }

    @Test
    void refusesUnbalancedTransactionsInCodeAndInTheDatabase() {
        var unbalanced = List.of(Posting.debit(LOAN_PRINCIPAL, BigDecimal.TEN), Posting.credit(BANK, BigDecimal.ONE));
        assertThatThrownBy(() -> transaction.execute(status -> ledger.post(loanId, "TEST", "u-" + loanId, unbalanced)))
                .isInstanceOf(IllegalArgumentException.class);

        String header = "INSERT INTO ledger_transaction (loan_id, kind, reference, booked_at) VALUES (?, 'TEST', ?, now())";
        assertThatThrownBy(() -> jdbc.update(header, loanId, "empty-" + loanId)).rootCause()
                .hasMessageContaining("does not balance");
        post("d-" + loanId);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO ledger_entry (transaction_id, account, debit)
                SELECT id, 'BANK', 5 FROM ledger_transaction WHERE reference = ?""", "d-" + loanId)).rootCause()
                .hasMessageContaining("does not balance");
    }

    @Test
    void needsTheCallersTransaction() {
        assertThatThrownBy(() -> ledger.post(loanId, "TEST", "n-" + loanId, DISBURSEMENT))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private boolean post(String reference) {
        return Boolean.TRUE.equals(
                transaction.execute(status -> ledger.post(loanId, "DISBURSEMENT", reference, DISBURSEMENT)));
    }

}
