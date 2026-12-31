package com.waris.lending.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import com.jayway.jsonpath.JsonPath;
import com.waris.lending.payment.PaymentService.Repayment;
import com.waris.lending.payment.gateway.PaymentGateway.Outcome;
import com.waris.lending.platform.event.PayoutRequested;
import com.waris.lending.platform.event.Topics;
import com.waris.lending.platform.test.IntegrationTest;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

@Import(TestGateway.class)
class PaymentSafetyTest extends IntegrationTest {

    private static final int CALLERS = 16;
    private static final BigDecimal AMOUNT = new BigDecimal("45840.00");

    @Autowired
    private PaymentService service;
    @Autowired
    private PaymentProcessor processor;
    @Autowired
    private PaymentStore payments;
    @Autowired
    private TestGateway gateway;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private ConsumerFactory<String, String> consumers;
    @LocalServerPort
    private int port;

    private final UUID loan = UUID.randomUUID();
    private final Actor borrower = new Actor("borrower-" + loan, Set.of(Role.APPLICANT));

    @BeforeEach
    void providerAccepts() {
        gateway.answer = id -> Outcome.SUCCEEDED;
    }

    @Test
    void theSameKeyPaysOnceUnderConcurrency() {
        paidOut();
        String key = key();
        List<Repayment> results = atOnce(() -> service.repay(borrower, loan, AMOUNT, key));

        assertThat(results).extracting(result -> result.payment().id()).containsOnly(results.get(0).payment().id());
        assertThat(results).filteredOn(Repayment::created).hasSize(1);
        assertOneSettledPayment(results.get(0).payment().id());
    }

    @Test
    void theSamePayoutRequestPaysOnceUnderConcurrency() {
        PayoutRequested request = payout();
        atOnce(() -> {
            service.payOut(request);
            return true;
        });
        assertOneSettledPayment(request.paymentId());
    }

    @Test
    void differentPayoutsOfOneLoanPayOnceUnderConcurrency() {
        List<Boolean> paid = atOnce(() -> {
            try {
                service.payOut(payout());
                return true;
            } catch (IllegalStateException expected) {
                return false;
            }
        });
        assertThat(paid).containsOnlyOnce(true);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment WHERE loan_id = ?", Long.class, loan)).isOne();
    }

    @Test
    void aFailedPayoutAllowsAnotherOne() {
        gateway.answer = id -> Outcome.DECLINED;
        PayoutRequested first = payout();
        service.payOut(first);
        assertThat(status(first.paymentId())).isEqualTo(PaymentStatus.FAILED);

        gateway.answer = id -> Outcome.SUCCEEDED;
        PayoutRequested second = payout();
        service.payOut(second);
        assertThat(status(second.paymentId())).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void aTimeoutStaysPendingAndIsNotSentAgainOnceTheProviderKnowsIt() {
        gateway.answer = id -> {
            throw new IllegalStateException("timeout");
        };
        PayoutRequested request = payout();
        service.payOut(request);
        assertThat(status(request.paymentId())).isEqualTo(PaymentStatus.PENDING);

        gateway.known.put(request.paymentId(), Outcome.PENDING);
        processor.recover();
        assertThat(status(request.paymentId())).isEqualTo(PaymentStatus.PENDING);

        gateway.known.put(request.paymentId(), Outcome.SUCCEEDED);
        atOnce(() -> {
            processor.recover();
            return true;
        });
        assertOneSettledPayment(request.paymentId());
    }

    @Test
    void aPaymentTheProviderNeverGotIsSentAgainWithTheSameReference() {
        gateway.answer = id -> {
            throw new IllegalStateException("connection refused");
        };
        PayoutRequested request = payout();
        service.payOut(request);
        gateway.answer = id -> Outcome.SUCCEEDED;
        processor.recover();
        assertThat(status(request.paymentId())).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(gateway.timesSent(request.paymentId())).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = { "CREATED", "PROCESSING" })
    void aCrashIsRecovered(String leftIn) {
        UUID id = UUID.randomUUID();
        payments.addLoanAccount(loan, borrower.id());
        jdbc.update("""
                INSERT INTO payment (id, kind, loan_id, borrower_id, idempotency_key, amount, status, created_at,
                    updated_at)
                VALUES (?, 'PAYOUT', ?, ?, ?, 1, ?, now(), now() - interval '4 minutes')""", id, loan, borrower.id(),
                id.toString(), leftIn);
        processor.recover();
        assertThat(status(id)).as("may still be running").isEqualTo(PaymentStatus.valueOf(leftIn));

        jdbc.update("UPDATE payment SET updated_at = now() - interval '6 minutes' WHERE id = ?", id);
        processor.recover();
        assertThat(status(id)).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void onlyTheBorrowerCanRepayAndOnlyAfterThePayout() {
        assertNotFound(borrower);
        paidOut();
        assertNotFound(new Actor("stranger", Set.of(Role.APPLICANT)));
        assertThatThrownBy(() -> service.repay(new Actor("bilal", Set.of(Role.ANALYST)), loan, AMOUNT, key()))
                .hasMessageContaining("needs the role");
    }

    @Test
    void theApiChecksTheKeyTheTokenAndTheOwner() throws Exception {
        paidOut();
        String token = IDENTITY.token(borrower.id(), "APPLICANT");
        String key = key();
        HttpResponse<String> first = repay(token, key, "100.00");
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(repay(token, key, "100").statusCode()).isEqualTo(200);
        assertThat(repay(token, key, "100.01").statusCode()).isEqualTo(409);
        assertThat(repay(token, "short", "100").statusCode()).isEqualTo(400);
        assertThat(repay(token, null, "100").statusCode()).isEqualTo(400);
        assertThat(repay(token, key(), "0").statusCode()).isEqualTo(400);
        assertThat(repay(token, key(), "1.001").statusCode()).isEqualTo(400);
        assertThat(repay(IDENTITY.tokenForOtherService(borrower.id(), "APPLICANT"), key(), "1").statusCode())
                .isEqualTo(401);

        String path = "/api/v1/payments/" + JsonPath.<String>read(first.body(), "$.id");
        assertThat(get(token, path).status()).isEqualTo(200);
        assertThat(get(IDENTITY.token("stranger", "APPLICANT"), path).status()).isEqualTo(404);
        assertThat(get(IDENTITY.token("chitra", "APPROVER"), path).status()).isEqualTo(200);
    }

    @Test
    void theDatabaseProtectsAmountsAndFinalPayments() {
        PayoutRequested request = paidOut();
        assertThatThrownBy(() -> jdbc.update("UPDATE payment SET amount = 1 WHERE id = ?", request.paymentId()))
                .rootCause().hasMessageContaining("permission denied");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM payment")).rootCause()
                .hasMessageContaining("permission denied");
        assertThatThrownBy(() -> jdbc.update("UPDATE payment SET status = 'FAILED' WHERE id = ?", request.paymentId()))
                .rootCause().hasMessageContaining("is final");
    }

    @Test
    void eventsTravelThroughKafkaAndBadOnesAreSetAside() {
        PayoutRequested request = payout();
        String event = """
                {"paymentId": "%s", "loanId": "%s", "borrowerId": "%s", "amount": 45840.00}"""
                .formatted(request.paymentId(), loan, borrower.id());
        kafka.send(Topics.PAYOUT_REQUESTED, loan.toString(), "not json " + loan);
        kafka.send(Topics.PAYOUT_REQUESTED, loan.toString(), event);
        kafka.send(Topics.PAYOUT_REQUESTED, loan.toString(), event);

        try (var consumer = consumers.createConsumer("test-" + loan, "")) {
            consumer.subscribe(List.of(Topics.PAYMENT_SETTLED, Topics.PAYOUT_REQUESTED + ".dead-letter"));
            var seen = new ArrayList<String>();
            await().atMost(Duration.ofSeconds(20)).until(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(message -> {
                    if (loan.toString().equals(message.key())) {
                        seen.add(message.value());
                    }
                });
                return seen.size() >= 2;
            });
            assertThat(seen).hasSize(2).anyMatch(value -> value.startsWith("not json"))
                    .anyMatch(value -> value.contains("\"succeeded\":true") && value.contains("45840.00"));
        }
        assertOneSettledPayment(request.paymentId());
    }

    private void assertOneSettledPayment(UUID id) {
        assertThat(status(id)).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(gateway.timesSent(id)).as("sent to the provider").isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE payload LIKE ?", Long.class,
                "%" + id + "%")).as("events").isOne();
    }

    private void assertNotFound(Actor actor) {
        assertThatThrownBy(() -> service.repay(actor, loan, AMOUNT, key())).isInstanceOf(DomainException.class)
                .hasMessageContaining("no active loan");
    }

    private PayoutRequested payout() {
        return new PayoutRequested(UUID.randomUUID(), loan, borrower.id(), new BigDecimal("45840.00"));
    }

    private PayoutRequested paidOut() {
        PayoutRequested request = payout();
        service.payOut(request);
        return request;
    }

    private PaymentStatus status(UUID id) {
        return payments.find(id).orElseThrow().status();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private HttpResponse<String> repay(String token, String key, String amount) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"loanId\": \"%s\", \"amount\": \"%s\"}".formatted(loan, amount)));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Runs the action on many threads that all start together. */
    private static <T> List<T> atOnce(Supplier<T> action) {
        ExecutorService threads = Executors.newFixedThreadPool(CALLERS);
        try {
            var start = new CountDownLatch(CALLERS);
            var running = IntStream.range(0, CALLERS).mapToObj(i -> CompletableFuture.supplyAsync(() -> {
                start.countDown();
                try {
                    start.await();
                } catch (InterruptedException ex) {
                    throw new IllegalStateException(ex);
                }
                return action.get();
            }, threads)).toList();
            return running.stream().map(CompletableFuture::join).toList();
        } finally {
            threads.shutdown();
        }
    }

}
