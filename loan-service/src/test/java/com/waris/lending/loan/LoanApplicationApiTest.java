package com.waris.lending.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.waris.lending.platform.test.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoanApplicationApiTest extends IntegrationTest {

    private static final String PATH = "/api/v1/applications";
    private static final String DETAILS = """
            {"businessName": "Sharma Textiles", "businessType": "PRIVATE_LIMITED", "requestedAmount": "500000.50",
             "tenorMonths": 12, "purpose": "Buy raw cotton", "operatingSince": "2018-04-01",
             "annualTurnover": "6000000"}""";

    private String applicant;
    private String analyst;
    private String approver;

    @BeforeEach
    void people() {
        applicant = IDENTITY.token("applicant-" + UUID.randomUUID(), "APPLICANT");
        analyst = IDENTITY.token("analyst-" + UUID.randomUUID(), "ANALYST");
        approver = IDENTITY.token("approver-" + UUID.randomUUID(), "APPROVER");
    }

    @Test
    void anApplicationGoesFromDraftToApprovedWithAFullAuditTrail() {
        String path = submitted();
        assertThat(post(analyst, path + "/start-review", null).status()).isEqualTo(204);
        long proposal = propose(analyst, path, "APPROVE");
        assertThat(status(path)).isEqualTo("DECISION_PROPOSED");
        assertThat(review(approver, path, proposal, "CONFIRM").status()).isEqualTo(204);

        Response result = get(applicant, path);
        assertThat(result.<String>read("$.status")).isEqualTo("APPROVED");
        assertThat(result.<String>read("$.requestedAmount")).isEqualTo("500000.50");
        assertThat(get(analyst, path + "/audit-events").<List<String>>read("$[*].action")).containsExactly(
                "APPLICATION_CREATED", "CONSENT_GRANTED", "CONSENT_GRANTED", "APPLICATION_SUBMITTED",
                "REVIEW_STARTED", "ELIGIBILITY_CHECKED", "DECISION_PROPOSED", "DECISION_CONFIRMED");
    }

    @Test
    void theProposerCannotReviewTheirOwnDecisionEvenWithBothRoles() {
        String both = IDENTITY.token("both-" + UUID.randomUUID(), "ANALYST", "APPROVER");
        String path = submitted();
        post(both, path + "/start-review", null);
        long proposal = propose(both, path, "APPROVE");

        assertThat(review(both, path, proposal, "CONFIRM").status()).isEqualTo(403);
        assertThat(status(path)).isEqualTo("DECISION_PROPOSED");
        assertThat(review(approver, path, proposal, "CONFIRM").status()).isEqualTo(204);
    }

    @Test
    void staffCannotWorkOnTheirOwnApplication() {
        String insider = IDENTITY.token("insider-" + UUID.randomUUID(), "APPLICANT", "ANALYST", "APPROVER");
        String path = submittedBy(insider);
        assertThat(post(insider, path + "/start-review", null).status()).isEqualTo(403);
        assertThat(get(insider, path + "/audit-events").status()).isEqualTo(403);
    }

    @Test
    void aReturnedProposalCannotBeConfirmedLater() {
        String path = submitted();
        post(analyst, path + "/start-review", null);
        long first = propose(analyst, path, "APPROVE");
        assertThat(review(approver, path, first, "RETURN").status()).isEqualTo(204);
        assertThat(status(path)).isEqualTo("IN_REVIEW");

        long second = propose(analyst, path, "REJECT");
        assertThat(review(approver, path, first, "CONFIRM").status()).isEqualTo(409);
        assertThat(review(approver, path, second, "CONFIRM").status()).isEqualTo(204);
        assertThat(status(path)).isEqualTo("REJECTED");
        assertThat(review(approver, path, second, "CONFIRM").status()).isEqualTo(409);
    }

    @Test
    void submittingNeedsEveryRequiredConsent() {
        String path = draft(applicant);
        consent(applicant, path, "APPLICATION_PROCESSING", "GRANTED");
        Response refused = post(applicant, path + "/submit", null);
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.<String>read("$.type")).endsWith("/consent-required");
        assertThat(refused.<String>read("$.detail")).contains("CREDIT_BUREAU_CHECK").doesNotContain("AI_DOCUMENT");
        consent(applicant, path, "CREDIT_BUREAU_CHECK", "GRANTED");
        assertThat(post(applicant, path + "/submit", null).status()).isEqualTo(204);
    }

    @Test
    void withdrawnConsentBlocksApprovalButNotRejection() {
        String path = submitted();
        post(analyst, path + "/start-review", null);
        long approval = propose(analyst, path, "APPROVE");
        consent(applicant, path, "CREDIT_BUREAU_CHECK", "REVOKED");

        assertThat(review(approver, path, approval, "CONFIRM").status()).isEqualTo(422);
        assertThat(review(approver, path, approval, "RETURN").status()).isEqualTo(204);
        long rejection = propose(analyst, path, "REJECT");
        assertThat(review(approver, path, rejection, "CONFIRM").status()).isEqualTo(204);
        assertThat(get(applicant, path + "/consents").<List<String>>read("$[*].action"))
                .containsExactly("GRANTED", "GRANTED", "REVOKED");
    }

    @Test
    void otherApplicantsCannotSeeOrChangeAnApplication() {
        String path = draft(applicant);
        String stranger = IDENTITY.token("stranger-" + UUID.randomUUID(), "APPLICANT");
        assertThat(get(stranger, path).status()).isEqualTo(404);
        assertThat(get(stranger, path + "/consents").status()).isEqualTo(404);
        assertThat(post(stranger, path + "/withdraw", null).status()).isEqualTo(404);
        assertThat(edit(stranger, path, 0).status()).isEqualTo(404);
        assertThat(get(stranger, PATH).<Integer>read("$.total")).isZero();
        assertThat(get(applicant, PATH).<Integer>read("$.total")).isEqualTo(1);
    }

    @Test
    void staffSeeAnApplicationOnlyAfterItIsSubmitted() {
        String path = draft(applicant);
        assertThat(get(analyst, path).status()).isEqualTo(404);
        consentToAll(applicant, path);
        post(applicant, path + "/submit", null);
        assertThat(get(analyst, path).status()).isEqualTo(200);
    }

    @Test
    void eachRoleCanDoOnlyItsOwnWork() {
        String path = submitted();
        assertThat(post(analyst, PATH, DETAILS).status()).isEqualTo(403);
        assertThat(post(applicant, path + "/start-review", null).status()).isEqualTo(403);
        assertThat(post(approver, path + "/start-review", null).status()).isEqualTo(403);
        assertThat(get(applicant, path + "/audit-events").status()).isEqualTo(403);
        post(analyst, path + "/start-review", null);
        assertThat(review(analyst, path, propose(analyst, path, "APPROVE"), "CONFIRM").status()).isEqualTo(403);
        assertThat(get(IDENTITY.token("nobody", "UNKNOWN_ROLE"), PATH).status()).isEqualTo(403);
    }

    @Test
    void onlyDraftsCanBeEditedAndOnlyFromTheLatestVersion() {
        String path = draft(applicant);
        assertThat(edit(applicant, path, 0).status()).isEqualTo(204);
        assertThat(edit(applicant, path, 0).status()).isEqualTo(409);
        consentToAll(applicant, path);
        post(applicant, path + "/submit", null);
        int version = get(applicant, path).read("$.version");
        assertThat(edit(applicant, path, version).status()).isEqualTo(409);
        assertThat(post(applicant, path + "/submit", null).status()).isEqualTo(409);
    }

    @Test
    void invalidRequestsNameTheFieldsAndHideInternals() {
        Response invalid = post(applicant, PATH, """
                {"businessName": " ", "businessType": "LLP", "requestedAmount": "10.123", "tenorMonths": 0,
                 "purpose": "Stock", "operatingSince": "2999-01-01", "annualTurnover": "-1"}""");
        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.<List<String>>read("$.fields[*].field"))
                .containsExactlyInAnyOrder("businessName", "requestedAmount", "tenorMonths",
                        "operatingSince", "annualTurnover");
        Response malformed = post(applicant, PATH, "{\"businessType\": \"UNKNOWN\"}");
        assertThat(malformed.status()).isEqualTo(400);
        assertThat(malformed.body()).doesNotContain("com.waris", "Exception");
        assertThat(get(applicant, PATH + "?size=101").status()).isEqualTo(400);
        assertThat(get(applicant, PATH + "?page=-1").status()).isEqualTo(400);
    }

    @Test
    void onlyTokensMeantForThisServiceAreAccepted() {
        assertThat(get(null, PATH).status()).isEqualTo(401);
        assertThat(get("not-a-token", PATH).status()).isEqualTo(401);
        assertThat(get(IDENTITY.forgedToken("x", "ANALYST"), PATH).status()).isEqualTo(401);
        assertThat(get(IDENTITY.expiredToken("x", "ANALYST"), PATH).status()).isEqualTo(401);
        assertThat(get(IDENTITY.tokenForOtherService("x", "ANALYST"), PATH).status()).isEqualTo(401);
        assertThat(get(IDENTITY.tokenFromOtherIssuer("x", "ANALYST"), PATH).status()).isEqualTo(401);
        assertThat(get(null, "/actuator/health/readiness").status()).isEqualTo(200);
        assertThat(get(analyst, "/actuator/info").status()).isEqualTo(403);
    }

    @Test
    void anApprovedApplicationGetsKeyFactsAndBecomesALoanOnce() {
        String path = submitted();
        assertThat(get(applicant, path + "/offer").status()).isEqualTo(409);
        post(analyst, path + "/start-review", null);
        review(approver, path, propose(analyst, path, "APPROVE"), "CONFIRM");

        Response facts = get(applicant, path + "/offer");
        assertThat(facts.<String>read("$.loanAmount")).isEqualTo("500000.50");
        assertThat(facts.<String>read("$.processingFee")).isEqualTo("10000.01");
        assertThat(facts.<String>read("$.taxOnFee")).isEqualTo("1800.00");
        assertThat(facts.<String>read("$.netDisbursed")).isEqualTo("488200.49");
        assertThat(facts.<String>read("$.annualInterestRate")).isEqualTo("18.00");
        assertThat(facts.<String>read("$.annualPercentageRate")).isEqualTo("22.63");
        assertThat(facts.<List<Object>>read("$.schedule")).hasSize(12);

        int offer = facts.read("$.offerId");
        String stranger = IDENTITY.token("stranger-" + UUID.randomUUID(), "APPLICANT");
        assertThat(get(stranger, path + "/offer").status()).isEqualTo(404);
        assertThat(accept(stranger, path, offer, true).status()).isEqualTo(404);
        assertThat(accept(analyst, path, offer, true).status()).isEqualTo(403);
        assertThat(accept(applicant, path, offer, false).status()).isEqualTo(400);
        assertThat(accept(applicant, path, offer + 1, true).status()).isEqualTo(409);
        Response loan = accept(applicant, path, offer, true);
        assertThat(loan.status()).isEqualTo(201);
        assertThat(loan.<String>read("$.status")).isEqualTo("AWAITING_DISBURSEMENT");
        assertThat(accept(applicant, path, offer, true).status()).isEqualTo(409);
    }

    @Test
    void anIneligibleApplicationCanBeRejectedButNotApproved() {
        String path = submitted(DETAILS.replace("6000000", "1500000"));
        post(analyst, path + "/start-review", null);
        assertThat(get(analyst, path + "/eligibility-checks/latest").<List<String>>read("$.failedRules"))
                .containsExactly("AMOUNT_TOO_HIGH_FOR_TURNOVER");
        Response refused = post(analyst, path + "/proposals", "{\"outcome\": \"APPROVE\", \"reason\": \"Trust me\"}");
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.<String>read("$.type")).endsWith("/not-eligible");
        assertThat(review(approver, path, propose(analyst, path, "REJECT"), "CONFIRM").status()).isEqualTo(204);
        assertThat(get(applicant, path + "/offer").status()).isEqualTo(409);
    }

    private Response accept(String token, String path, int offer, boolean read) {
        return post(token, path + "/offer/accept", """
                {"offerId": %d, "keyFactsRead": %s}""".formatted(offer, read));
    }

    private String draft(String token) {
        return draft(token, DETAILS);
    }

    private String draft(String token, String details) {
        Response created = post(token, PATH, details);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return PATH + "/" + created.<String>read("$.id");
    }

    private String submitted() {
        return submitted(DETAILS);
    }

    private String submitted(String details) {
        return submit(applicant, draft(applicant, details));
    }

    private String submittedBy(String token) {
        return submit(token, draft(token));
    }

    private String submit(String token, String path) {
        consentToAll(token, path);
        assertThat(post(token, path + "/submit", null).status()).isEqualTo(204);
        return path;
    }

    private void consentToAll(String token, String path) {
        consent(token, path, "APPLICATION_PROCESSING", "GRANTED");
        consent(token, path, "CREDIT_BUREAU_CHECK", "GRANTED");
    }

    private void consent(String token, String path, String purpose, String action) {
        Response saved = post(token, path + "/consents", """
                {"purpose": "%s", "action": "%s", "noticeVersion": "2026-12"}""".formatted(purpose, action));
        assertThat(saved.status()).as(saved.body()).isEqualTo(201);
    }

    private Response edit(String token, String path, int version) {
        return send(token, "PUT", path, "{\"version\": %d, \"details\": %s}".formatted(version, DETAILS));
    }

    private long propose(String token, String path, String outcome) {
        Response saved = post(token, path + "/proposals", """
                {"outcome": "%s", "reason": "Based on the statements"}""".formatted(outcome));
        assertThat(saved.status()).as(saved.body()).isEqualTo(201);
        return saved.<Number>read("$.id").longValue();
    }

    private Response review(String token, String path, long proposal, String verdict) {
        return post(token, path + "/reviews", """
                {"proposalId": %d, "verdict": "%s", "reason": "Checked"}""".formatted(proposal, verdict));
    }

    private String status(String path) {
        return get(applicant, path).read("$.status");
    }

}
