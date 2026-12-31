package com.waris.lending.loan.servicing;

import static com.waris.lending.loan.ledger.Account.INTEREST_INCOME;
import static com.waris.lending.loan.ledger.Account.LOAN_PRINCIPAL;
import static com.waris.lending.loan.ledger.Account.REFUND_PAYABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import com.waris.lending.loan.ledger.Account;
import com.waris.lending.loan.ledger.Ledger;
import com.waris.lending.platform.event.PaymentKind;
import com.waris.lending.platform.event.PaymentSettled;
import com.waris.lending.platform.event.Topics;
import com.waris.lending.platform.test.IntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** A loan of 500,000 over 12 months at 18%: 488,200 is paid out after charges, and 550,079.95 is repaid in all. */
class LoanServicingTest extends IntegrationTest {

    private static final BigDecimal NET = new BigDecimal("488200.00");

    @Autowired
    private LoanService service;
    @Autowired
    private Ledger ledger;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private EntityManager entities;
    @Autowired
    private KafkaTemplate<String, String> kafka;

    private final String applicant = IDENTITY.token("applicant-" + UUID.randomUUID(), "APPLICANT");
    private final String analyst = IDENTITY.token("analyst-" + UUID.randomUUID(), "ANALYST");
    private final String approver = IDENTITY.token("approver-" + UUID.randomUUID(), "APPROVER");
    private String application;
    private UUID loan;

    @BeforeEach
    void acceptedLoan() {
        String path = "/api/v1/applications/" + post(applicant, "/api/v1/applications", """
                {"businessName": "Sharma Textiles", "businessType": "PRIVATE_LIMITED", "requestedAmount": "500000",
                 "tenorMonths": 12, "purpose": "Stock", "operatingSince": "2018-04-01",
                 "annualTurnover": "6000000"}""").<String>read("$.id");
        for (String purpose : List.of("APPLICATION_PROCESSING", "CREDIT_BUREAU_CHECK")) {
            post(applicant, path + "/consents", """
                    {"purpose": "%s", "action": "GRANTED", "noticeVersion": "1"}""".formatted(purpose));
        }
        post(applicant, path + "/submit", null);
        post(analyst, path + "/start-review", null);
        int proposal = post(analyst, path + "/proposals", """
                {"outcome": "APPROVE", "reason": "Steady cash flow"}""").read("$.id");
        post(approver, path + "/reviews", """
                {"proposalId": %d, "verdict": "CONFIRM", "reason": "Checked"}""".formatted(proposal));
        int offer = get(applicant, path + "/offer").read("$.offerId");
        loan = UUID.fromString(post(applicant, path + "/offer/accept", """
                {"offerId": %d, "keyFactsRead": true}""".formatted(offer)).read("$.id"));
        application = path;
    }

    @Test
    void aPayoutResultFromKafkaActivatesTheLoanOnce() {
        assertThat(jdbc.queryForObject("SELECT payload FROM outbox_event WHERE event_key = ?", String.class,
                loan.toString())).contains(payoutId().toString()).contains("488200.00");
        String event = """
                {"paymentId": "%s", "loanId": "%s", "kind": "PAYOUT", "succeeded": true, "amount": 488200.00}"""
                .formatted(payoutId(), loan);
        kafka.send(Topics.PAYMENT_SETTLED, loan.toString(), event);
        kafka.send(Topics.PAYMENT_SETTLED, loan.toString(), event);
        await().atMost(Duration.ofSeconds(20)).until(() -> status().equals("ACTIVE"));
        awaitSchedule();

        settle(payoutId(), PaymentKind.PAYOUT, true, NET);
        assertThat(balance(LOAN_PRINCIPAL)).isEqualByComparingTo("500000");
        Response statement = get(applicant, "/api/v1/loans/" + loan);
        assertThat(statement.<String>read("$.principalOutstanding")).isEqualTo("500000.00");
        assertThat(statement.<String>read("$.totalPaid")).isEqualTo("0.00");
        assertThat(statement.<List<Object>>read("$.instalments")).hasSize(12);
        assertThat(get(IDENTITY.token("stranger", "APPLICANT"), "/api/v1/loans/" + loan).status()).isEqualTo(404);
    }

    @Test
    void theLoanIsFoundFromItsApplicationByTheBorrowerAndStaffOnly() {
        for (String reader : List.of(applicant, analyst)) {
            assertThat(get(reader, application + "/loan").<String>read("$.id")).isEqualTo(loan.toString());
        }
        assertThat(get(IDENTITY.token("stranger", "APPLICANT"), application + "/loan").status()).isEqualTo(404);
    }

    @Test
    void repaymentsCoverInterestFirstThenCloseTheLoan() {
        activate();
        UUID first = UUID.randomUUID();
        settle(first, PaymentKind.REPAYMENT, true, new BigDecimal("8000"));
        settle(first, PaymentKind.REPAYMENT, true, new BigDecimal("8000"));
        settle(UUID.randomUUID(), PaymentKind.REPAYMENT, false, new BigDecimal("9999"));
        // The first month's interest is 7,500, so 500 is left for principal.
        assertThat(balance(INTEREST_INCOME)).isEqualByComparingTo("-7500");
        assertThat(balance(LOAN_PRINCIPAL)).isEqualByComparingTo("499500");

        IntStream.range(0, 8).mapToObj(i -> CompletableFuture.runAsync(
                () -> settle(UUID.randomUUID(), PaymentKind.REPAYMENT, true, new BigDecimal("67760"))))
                .toList().forEach(CompletableFuture::join);
        assertThat(status()).isEqualTo("CLOSED");
        assertThat(balance(LOAN_PRINCIPAL)).isZero();
        BigDecimal interest = balance(INTEREST_INCOME).negate();
        assertThat(balance(REFUND_PAYABLE).negate())
                .isEqualByComparingTo(new BigDecimal("550080").subtract(new BigDecimal("500000")).subtract(interest));

        settle(UUID.randomUUID(), PaymentKind.REPAYMENT, true, BigDecimal.TEN);
        assertThat(balance(INTEREST_INCOME).negate()).as("late money is owed back").isEqualByComparingTo(interest);
    }

    @Test
    void aFailedPayoutIsRetriedByAnApproverOnly() {
        UUID failed = payoutId();
        settle(failed, PaymentKind.PAYOUT, false, NET);
        assertThat(status()).isEqualTo("DISBURSEMENT_FAILED");
        String retry = "/api/v1/loans/" + loan + "/retry-disbursement";
        assertThat(post(applicant, retry, null).status()).isEqualTo(403);
        assertThat(post(analyst, retry, null).status()).isEqualTo(403);
        assertThat(post(approver, retry, null).status()).isEqualTo(200);
        assertThat(post(approver, retry, null).status()).isEqualTo(409);
        assertThat(payoutId()).isNotEqualTo(failed);

        settle(failed, PaymentKind.PAYOUT, false, NET);
        assertThat(status()).as("the old failure is ignored").isEqualTo("AWAITING_DISBURSEMENT");
        activate();
    }

    @Test
    void countsDaysPastDueFromTheOldestUnpaidInstalment() {
        // The payout happened in the past, before the event that makes the schedule is sent.
        transaction.executeWithoutResult(status -> {
            settle(payoutId(), PaymentKind.PAYOUT, true, NET);
            entities.flush();
            jdbc.update("UPDATE loan SET disbursed_at = now() - interval '1 month 10 days' WHERE id = ?", loan);
        });
        awaitSchedule();
        assertThat(get(applicant, "/api/v1/loans/" + loan).<Integer>read("$.daysPastDue")).isBetween(8, 12);
        settle(UUID.randomUUID(), PaymentKind.REPAYMENT, true, new BigDecimal("45840"));
        Response paid = get(applicant, "/api/v1/loans/" + loan);
        assertThat(paid.<Integer>read("$.daysPastDue")).isZero();
        assertThat(paid.<Boolean>read("$.instalments[0].paid")).isTrue();
        assertThat(paid.<Boolean>read("$.instalments[1].paid")).isFalse();
    }

    @Test
    void bothSchedulesAndTheTransactionsTellTheSameStory() {
        String path = "/api/v1/loans/" + loan;
        assertThat(get(applicant, path + "/transactions").<List<Object>>read("$")).isEmpty();
        assertThat(get(analyst, path + "/lender-schedule").<List<Object>>read("$.receipts")).isEmpty();
        activate();
        settle(UUID.randomUUID(), PaymentKind.REPAYMENT, true, new BigDecimal("8000"));

        Response borrower = get(applicant, path);
        assertThat(borrower.<String>read("$.instalments[0].principal")).isEqualTo("38340.00");
        assertThat(borrower.<String>read("$.instalments[0].interest")).isEqualTo("7500.00");
        assertThat(borrower.<String>read("$.instalments[0].received")).isEqualTo("8000.00");
        assertThat(borrower.<Boolean>read("$.instalments[0].paid")).isFalse();
        assertThat(borrower.<String>read("$.instalments[0].balanceAfter")).isEqualTo("461660.00");
        assertThat(borrower.<String>read("$.instalments[11].balanceAfter")).isEqualTo("0.00");

        Response lender = get(approver, path + "/lender-schedule");
        assertThat(lender.<String>read("$.receipts[0].interestReceived")).isEqualTo("7500.00");
        assertThat(lender.<String>read("$.receipts[0].principalReceived")).isEqualTo("500.00");
        assertThat(lender.<String>read("$.receipts[0].stillDue")).isEqualTo("37840.00");
        assertThat(lender.<String>read("$.paidOut")).isEqualTo("488200.00");
        assertThat(lender.<String>read("$.received")).isEqualTo("8000.00");
        assertThat(lender.<String>read("$.principalOutstanding")).isEqualTo("499500.00");
        assertThat(lender.<String>read("$.interestEarned")).isEqualTo("7500.00");
        assertThat(lender.<String>read("$.feeEarned")).isEqualTo("10000.00");
        assertThat(lender.<String>read("$.taxToPay")).isEqualTo("1800.00");

        Response transactions = get(applicant, path + "/transactions");
        assertThat(transactions.<List<String>>read("$[*].kind")).containsExactly("REPAYMENT", "DISBURSEMENT");
        assertThat(transactions.<List<String>>read("$[*].amount")).containsExactly("8000.00", "488200.00");
        assertThat(transactions.<String>read("$[1].fee")).isEqualTo("10000.00");
    }

    @Test
    void thePayoutOpensThreeAccountsWithTheirSchedulesOnce() {
        String path = "/api/v1/loans/" + loan;
        assertThat(get(analyst, path + "/accounts").<List<Object>>read("$")).isEmpty();
        assertThat(get(applicant, path).<String>read("$.accountId")).isNull();
        assertThatThrownBy(() -> service.openAccounts(loan)).hasMessageContaining("not paid out");
        activate();
        service.openAccounts(loan);
        String event = "{\"loanId\": \"%s\"}".formatted(loan);
        kafka.send(Topics.LOAN_DISBURSED, loan.toString(), event).join();

        Response staff = get(analyst, path + "/accounts");
        assertThat(staff.<List<String>>read("$[*].holder")).containsExactly("BORROWER", "LENDER", "ORIGINATOR");
        List<String> ids = staff.read("$[*].accountId");
        assertThat(ids.get(0)).matches("BOR-\\d{8}");
        String number = ids.get(0).substring(4);
        assertThat(ids).containsExactly("BOR-" + number, "LEN-" + number, "ORG-" + number);
        for (int month = 0; month < 12; month++) {
            BigDecimal[] amounts = new BigDecimal[3];
            for (int account = 0; account < 3; account++) {
                amounts[account] = new BigDecimal(
                        staff.<String>read("$[%d].schedule[%d].amount".formatted(account, month)));
            }
            assertThat(amounts[1].add(amounts[2])).as("month %d", month + 1).isEqualByComparingTo(amounts[0]);
        }
        assertThat(staff.<String>read("$[0].schedule[0].amount")).isEqualTo("45840.00");
        assertThat(staff.<String>read("$[2].schedule[0].amount")).isEqualTo("0.00");

        Response own = get(applicant, path + "/accounts");
        assertThat(own.<List<String>>read("$[*].accountId")).containsExactly(ids.get(0));
        assertThat(get(applicant, path).<String>read("$.accountId")).isEqualTo(ids.get(0));
        assertThat(get(approver, path + "/lender-schedule").<String>read("$.accountId")).isEqualTo(ids.get(1));
        assertThat(get(IDENTITY.token("stranger", "APPLICANT"), path + "/accounts").status()).isEqualTo(404);
    }

    @Test
    void theLenderScheduleIsForStaffAndTransactionsAreForTheBorrowerAndStaff() {
        String path = "/api/v1/loans/" + loan;
        String stranger = IDENTITY.token("stranger", "APPLICANT");
        assertThat(get(applicant, path + "/lender-schedule").status()).isEqualTo(403);
        assertThat(get(stranger, path + "/lender-schedule").status()).isEqualTo(403);
        assertThat(get(stranger, path + "/transactions").status()).isEqualTo(404);
        assertThat(get(analyst, path + "/transactions").status()).isEqualTo(200);
    }

    @Test
    void theProductAndTheContractNameTheSameVersion() {
        Response product = get(applicant, "/api/v1/product");
        assertThat(product.<String>read("$.name")).isEqualTo("Working capital loan");
        assertThat(get(applicant, application + "/offer").<String>read("$.policyVersion"))
                .isEqualTo(product.read("$.version"));
    }

    private void activate() {
        settle(payoutId(), PaymentKind.PAYOUT, true, NET);
        assertThat(status()).isEqualTo("ACTIVE");
        awaitSchedule();
    }

    /** The schedule comes a moment after the payout, through Kafka. */
    private void awaitSchedule() {
        await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM loan_account WHERE loan_id = ?", Integer.class, loan) == 3);
    }

    private void settle(UUID payment, PaymentKind kind, boolean succeeded, BigDecimal amount) {
        service.settle(new PaymentSettled(payment, loan, kind, succeeded, amount));
    }

    private BigDecimal balance(Account account) {
        return ledger.balance(loan, account);
    }

    private String status() {
        return jdbc.queryForObject("SELECT status FROM loan WHERE id = ?", String.class, loan);
    }

    private UUID payoutId() {
        return jdbc.queryForObject("SELECT payout_id FROM loan WHERE id = ?", UUID.class, loan);
    }

}
