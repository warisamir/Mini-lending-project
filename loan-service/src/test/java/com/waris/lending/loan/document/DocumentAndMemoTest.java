package com.waris.lending.loan.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import com.waris.lending.loan.agent.AgentEvaluator;
import com.waris.lending.loan.agent.AiProvider;
import com.waris.lending.platform.test.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** One review, from upload to memo. The model is a stand-in that knows the labels of the test documents. */
@Import(DocumentAndMemoTest.FakeModel.class)
class DocumentAndMemoTest extends IntegrationTest {

    private static final String OWNER = IDENTITY.token("owner", "AI_OWNER");
    private static final String ANALYST = IDENTITY.token("bilal", "ANALYST");
    private static final String STATEMENT = """
            Account Name : SHARMA TEXTILES PVT LTD
            Account No : 30211456789012
            Statement Period : 01/04/2025 to 30/09/2025
            Opening Balance : 1,20,000.00
            Total Debits : 28,40,500.00
            Total Credits : 30,75,250.00
            Closing Balance : 3,54,750.00""";

    private static final String TRANSACTIONS = """
            Account Name : %s
            Opening Balance : 1,20,000.00
            01/04/2025 RENT 20,000.00 1,00,000.00
            03/04/2025 NEFT ACME TRADERS 15,000.00 1,15,000.00
            04/04/2025 POWER 10,000.00 1,05,000.00
            05/04/2025 NEFT BHARAT STORES 20,000.00 1,25,000.00
            06/04/2025 WAGES 18,000.00 1,07,000.00
            08/04/2025 NEFT CITY MART 18,000.00 1,25,000.00""";

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeModel {

        static final List<String> SEEN = new ArrayList<>();
        static Function<String, String> answer;

        @Bean
        AiProvider provider() {
            return request -> {
                SEEN.add(request.user());
                return new AiProvider.Reply(answer.apply(request.user()), 10);
            };
        }

    }

    @Autowired
    private DocumentAgent agent;
    @Autowired
    private AgentEvaluator evaluator;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper json;

    private String applicant;
    private String path;

    @BeforeEach
    void draft() {
        FakeModel.SEEN.clear();
        FakeModel.answer = data -> "nonsense";
        applicant = IDENTITY.token("asha-" + UUID.randomUUID(), "APPLICANT");
        Response created = post(applicant, "/api/v1/applications", """
                {"businessName": "Sharma Textiles Private Limited", "businessType": "PRIVATE_LIMITED",
                 "requestedAmount": "500000", "tenorMonths": 12, "purpose": "Raw cotton",
                 "operatingSince": "2018-04-01", "annualTurnover": "6000000"}""");
        path = "/api/v1/applications/" + created.<String>read("$.id");
        consent("APPLICATION_PROCESSING", "GRANTED");
    }

    @Test
    void uploadsAreCheckedEncryptedAndPrivate() {
        byte[] file = Pdf.of(STATEMENT);
        Response uploaded = upload(applicant, "BANK_STATEMENT", file);
        assertThat(uploaded.status()).as(uploaded.body()).isEqualTo(201);
        assertThat(uploaded.<Integer>read("$.pages")).isEqualTo(1);
        assertThat(uploaded.<Boolean>read("$.hasText")).isTrue();
        assertThat(upload(applicant, "BANK_STATEMENT", file).status()).isEqualTo(409);
        assertThat(upload(applicant, "BANK_STATEMENT", "GIF89a".getBytes()).status()).isEqualTo(422);
        assertThat(upload(applicant, "SELFIE", file).status()).isEqualTo(400);
        assertThat(upload(applicant, "BANK_STATEMENT", new byte[5 * 1024 * 1024 + 1]).status()).isEqualTo(413);

        byte[] stored = jdbc.queryForObject("SELECT content || page_text FROM loan_document WHERE id = ?", byte[].class,
                UUID.fromString(uploaded.read("$.id")));
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("PDF", "SHARMA", "3,54,750");

        String content = path + "/documents/" + uploaded.<String>read("$.id") + "/content";
        assertThat(get(applicant, content).status()).isEqualTo(200);
        String stranger = IDENTITY.token("stranger", "APPLICANT");
        assertThat(get(stranger, content).status()).isEqualTo(404);
        assertThat(get(stranger, path + "/documents").status()).isEqualTo(404);
        assertThat(upload(stranger, "BANK_STATEMENT", Pdf.of("x")).status()).isEqualTo(404);
        assertThat(get(ANALYST, content).status()).as("staff do not see drafts").isEqualTo(404);
        assertThat(upload(ANALYST, "BANK_STATEMENT", Pdf.of("x")).status()).isEqualTo(403);
        for (String statement : List.of("UPDATE loan_document SET kind = 'x'", "DELETE FROM loan_document",
                "UPDATE document_reading SET fields = ''", "DELETE FROM credit_memo")) {
            assertThatThrownBy(() -> jdbc.update(statement)).rootCause().hasMessageContaining("permission denied");
        }
    }

    @Test
    void withoutConsentNothingIsStoredOrSentToTheModel() {
        consent("APPLICATION_PROCESSING", "REVOKED");
        assertThat(upload(applicant, "BANK_STATEMENT", Pdf.of(STATEMENT)).status()).isEqualTo(422);
        consent("APPLICATION_PROCESSING", "GRANTED");
        String id = upload(applicant, "BANK_STATEMENT", Pdf.of(STATEMENT)).read("$.id");
        startReview();
        assertThat(analyse(id).status()).isEqualTo(422);
        assertThat(post(ANALYST, path + "/memo", null).status()).isEqualTo(422);
        consent("AI_DOCUMENT_ANALYSIS", "GRANTED");
        consent("AI_DOCUMENT_ANALYSIS", "REVOKED");
        assertThat(analyse(id).status()).isEqualTo(422);
        assertThat(FakeModel.SEEN).isEmpty();
    }

    @Test
    void theLabelsOfEveryTestDocumentCanBeFoundInIt() {
        for (var one : evaluator.cases(agent)) {
            long found = json.readTree(perfect(json.writeValueAsString(one.input()))).path("fields").valueStream()
                    .filter(field -> !field.path("value").asString().isEmpty()).count();
            long expected = one.expected().values().stream().filter(value -> !value.isNull()).count();
            assertThat(found).as(one.name()).isEqualTo(expected);
        }
    }

    @Test
    void aReviewGoesFromDocumentToMemo() {
        String id = upload(applicant, "BANK_STATEMENT", Pdf.of(STATEMENT)).read("$.id");
        String scan = upload(applicant, "GST_ANNUAL_RETURN", Pdf.of("", "")).read("$.id");
        consent("AI_DOCUMENT_ANALYSIS", "GRANTED");
        startReview();
        assertThat(get(ANALYST, path + "/memo").status()).isEqualTo(404);

        // Not released: a person does the work, and nothing leaves the service.
        assertThat(analyse(id).<String>read("$.status")).isEqualTo("MANUAL");
        assertThat(analyse(scan).<String>read("$.reason")).contains("scan");
        assertThat(FakeModel.SEEN).isEmpty();

        FakeModel.answer = this::perfect;
        release("DOCUMENT");
        FakeModel.SEEN.clear();
        FakeModel.answer = data -> fields(Map.of("ACCOUNT_HOLDER", "SHARMA TEXTILES PVT LTD", "PERIOD_START", "01/04/2025",
                "PERIOD_END", "30/09/2025", "OPENING_BALANCE", "1,20,000.00", "CLOSING_BALANCE", "3,54,750.00",
                "TOTAL_CREDITS", "30,75,250.00", "TOTAL_DEBITS", "28,40,500.00"));
        Response read = analyse(id);
        assertThat(read.<String>read("$.status")).as(read.body()).isEqualTo("READ");
        assertThat(read.<List<String>>read("$.reading.fields[?(@.name=='CLOSING_BALANCE')].value"))
                .containsExactly("354750.00");
        assertThat(read.<List<String>>read("$.reading.warnings")).isEmpty();
        assertThat(FakeModel.SEEN).singleElement().asString().contains("[NUMBER]").doesNotContain("30211456789012");
        assertThat(get(applicant, path + "/documents").body()).doesNotContain("354750.00");
        assertThat(get(ANALYST, path + "/documents").body()).contains("354750.00");

        // An invented balance is refused, and the earlier reading stays.
        FakeModel.answer = data -> fields(Map.of("CLOSING_BALANCE", "99,54,750.00"));
        assertThat(analyse(id).<String>read("$.status")).isEqualTo("MANUAL");

        Response facts = post(ANALYST, path + "/memo", null);
        assertThat(facts.<String>read("$.status")).as(facts.body()).isEqualTo("FACTS_ONLY");
        assertThat(facts.<List<String>>read("$.facts[?(@.kind=='CONCERN')].id"))
                .containsExactly("gst-annual-return-unread", "registration-certificate-missing", "cash-unread");
        assertThat(facts.body()).contains("Rs 61,34,000", "matches the application").doesNotContain("SHARMA");

        FakeModel.answer = DocumentAndMemoTest::carefulMemo;
        release("CREDIT_MEMO");
        FakeModel.SEEN.clear();
        Response memo = post(ANALYST, path + "/memo", null);
        assertThat(memo.<String>read("$.status")).as(memo.body()).isEqualTo("DRAFTED");
        assertThat(FakeModel.SEEN).singleElement().asString().doesNotContainIgnoringCase("sharma")
                .doesNotContain("Raw cotton");
        assertThat(get(IDENTITY.token("chitra", "APPROVER"), path + "/memo").body()).isEqualTo(memo.body());
        assertThat(get(applicant, path + "/memo").status()).isEqualTo(403);
        assertThat(post(applicant, path + "/memo", null).status()).isEqualTo(403);
        assertThat(get(ANALYST, path + "/audit-events").<List<String>>read("$[*].action")).contains("DOCUMENT_UPLOADED",
                "DOCUMENT_READ_BY_AI", "MEMO_DRAFTED_BY_AI");
    }

    @Test
    void theChecksOfAReviewAreForStaffAndNeedNoModel() {
        upload(applicant, "BANK_STATEMENT", Pdf.of(TRANSACTIONS.formatted("SHARMA TEXTILES PVT LTD")));
        upload(applicant, "GST_ANNUAL_RETURN", Pdf.of("Sharma Textiles Private Limited\nGSTIN 27AAPFU0939F1ZV"));
        String checks = path + "/checks";
        startReview();
        assertThat(get(ANALYST, checks).status()).isEqualTo(404);
        assertThat(post(applicant, checks, null).status()).isEqualTo(403);
        assertThat(post(IDENTITY.token("chitra", "APPROVER"), checks, null).status()).isEqualTo(403);

        Response found = post(ANALYST, checks, null);
        assertThat(found.status()).as(found.body()).isEqualTo(200);
        assertThat(found.<List<String>>read("$.findings.identity[*].id")).containsExactly("bank-statement-name",
                "gst-annual-return-name", "gstin", "pan-type", "official-registers");
        assertThat(found.<List<String>>read("$.findings.identity[?(@.kind=='CONCERN')].id")).containsExactly("pan-type");
        assertThat(found.<List<String>>read("$.findings.signals[*].id")).containsExactly("signals-none");
        assertThat(found.<String>read("$.noAnalysis")).contains("not allowed AI");
        assertThat(found.body()).doesNotContain("AAPFU0939F");
        assertThat(FakeModel.SEEN).isEmpty();

        consent("AI_DOCUMENT_ANALYSIS", "GRANTED");
        assertThat(post(ANALYST, checks, null).<String>read("$.noAnalysis")).contains("evaluation");
        FakeModel.answer = DocumentAndMemoTest::carefulExplanation;
        release("CASH_FLOW");
        FakeModel.SEEN.clear();
        Response explained = post(ANALYST, checks, null);
        assertThat(explained.<List<String>>read("$.analysis.findings[*].citations[*]")).as(explained.body())
                .contains("cash-balance");
        assertThat(FakeModel.SEEN).singleElement().asString().doesNotContainIgnoringCase("sharma")
                .doesNotContain("ACME", "\"concern\"");
        assertThat(get(IDENTITY.token("chitra", "APPROVER"), checks).body()).isEqualTo(explained.body());
        assertThat(get(applicant, checks).status()).isEqualTo(403);
        assertThat(get(ANALYST, path + "/audit-events").<List<String>>read("$[*].action")).contains("REVIEW_CHECKS_RUN");
        for (String statement : List.of("UPDATE review_check SET findings = ''", "DELETE FROM document_fingerprint")) {
            assertThatThrownBy(() -> jdbc.update(statement)).rootCause().hasMessageContaining("permission denied");
        }
    }

    @Test
    void findsAStatementThatSomeoneElseAlreadyUsed() {
        String amount = "7" + System.nanoTime() % 1_000_000 + ".00";
        String text = TRANSACTIONS + "\n09/04/2025 LATE FEE " + amount + " "
                + new BigDecimal("125000.00").subtract(new BigDecimal(amount)).toPlainString();
        byte[] original = Pdf.of(text.formatted("VERMA STEEL"));
        upload(applicant, "BANK_STATEMENT", original);
        String first = path.substring(path.lastIndexOf('/') + 1);
        String firstApplicant = applicant;

        draft();
        upload(applicant, "BANK_STATEMENT", Pdf.of(text.formatted("SHARMA TEXTILES PVT LTD")));
        upload(applicant, "BANK_STATEMENT", original);
        startReview();
        assertThat(post(ANALYST, path + "/checks", null).<List<String>>read("$.findings.related"))
                .as("a draft of someone else stays private").isEmpty();

        String second = path;
        path = "/api/v1/applications/" + first;
        applicant = firstApplicant;
        startReview();
        Response found = post(ANALYST, second + "/checks", null);
        assertThat(found.<List<String>>read("$.findings.signals[*].id")).as(found.body())
                .containsExactly("signal-same-file", "signal-same-transactions");
        assertThat(found.<List<String>>read("$.findings.related")).containsExactly(first);
    }

    private void release(String name) {
        Response card = post(OWNER, "/api/v1/agents/" + name + "/evaluations", null);
        assertThat(card.<Boolean>read("$.passed")).as(card.body()).isTrue();
        assertThat(post(OWNER, "/api/v1/agents/" + name + "/approvals",
                "{\"scorecardId\": %s}".formatted(card.<Integer>read("$.id"))).status()).isEqualTo(204);
    }

    /** Finds each labelled value in the text of the test document it was given. */
    private String perfect(String data) {
        JsonNode input = json.readTree(data.substring(data.indexOf('{'), data.lastIndexOf('}') + 1));
        for (var one : evaluator.cases(agent)) {
            var prepared = agent.prepare(json.treeToValue(one.input(), DocumentAgent.Input.class));
            if (!json.valueToTree(prepared).path("pages").equals(input.path("pages"))
                    && !one.input().path("pages").equals(input.path("pages"))) {
                continue;
            }
            List<Map<String, String>> found = new ArrayList<>();
            one.expected().forEach((name, value) -> {
                if (!value.isNull()) {
                    find(prepared, FieldName.valueOf(name), value.asString(), found);
                }
            });
            return output(prepared.kind(), found);
        }
        throw new IllegalStateException("Unknown document");
    }

    private static void find(DocumentAgent.Input input, FieldName name, String wanted, List<Map<String, String>> found) {
        for (var page : input.pages()) {
            for (String line : page.text().split("\n")) {
                for (int from = 0; from < line.length(); from++) {
                    for (int to = line.length(); to > from; to--) {
                        String value = line.substring(from, to);
                        if (value.equals(value.strip()) && name.read(value).filter(wanted::equals).isPresent()) {
                            found.add(Map.of("name", name.name(), "page", page.id(), "quote", line, "value", value));
                            return;
                        }
                    }
                }
            }
        }
    }

    /** Raises every concern and quotes the facts word for word. */
    private static String carefulMemo(String data) {
        JsonMapper json = new JsonMapper();
        JsonNode input = json.readTree(data.substring(data.indexOf('{'), data.lastIndexOf('}') + 1));
        List<Object> strengths = new ArrayList<>();
        List<Object> risks = new ArrayList<>();
        for (JsonNode fact : input.path("facts")) {
            var point = Map.of("text", fact.path("text"), "citations", List.of(fact.path("id")));
            switch (fact.path("kind").asString()) {
                case "CONCERN" -> risks.add(point);
                case "GOOD" -> strengths.add(point);
                default -> {
                }
            }
        }
        return json.writeValueAsString(Map.of("strengths", strengths, "risks", risks, "questions", List.of(), "summary",
                input.path("facts").path(0).path("text")));
    }

    private String fields(Map<String, String> values) {
        List<Map<String, String>> found = new ArrayList<>();
        values.forEach((name, value) -> found.add(Map.of("name", name, "page", "page-1", "quote", STATEMENT.lines()
                .filter(line -> line.contains(value)).findFirst().orElse("Closing Balance : " + value), "value", value)));
        return output(DocumentKind.BANK_STATEMENT, found);
    }

    /** One finding for each fact that is not only a detail, in the words of the fact. */
    private static String carefulExplanation(String data) {
        JsonMapper json = new JsonMapper();
        JsonNode input = json.readTree(data.substring(data.indexOf('{'), data.lastIndexOf('}') + 1));
        List<Object> findings = new ArrayList<>();
        for (JsonNode fact : input.path("facts")) {
            if (!fact.path("kind").asString().equals("PLAIN")) {
                findings.add(Map.of("text", fact.path("text"), "citations", List.of(fact.path("id"))));
            }
        }
        return json.writeValueAsString(Map.of("findings", findings, "questions", List.of(), "summary",
                input.path("facts").path(0).path("text")));
    }

    /** Adds an empty entry for each value that was not found. */
    private String output(DocumentKind kind, List<Map<String, String>> found) {
        List<Map<String, String>> all = new ArrayList<>(found);
        for (FieldName name : kind.fields()) {
            if (found.stream().noneMatch(one -> one.get("name").equals(name.name()))) {
                all.add(Map.of("name", name.name(), "page", "", "quote", "", "value", ""));
            }
        }
        return json.writeValueAsString(Map.of("notes", "n", "fields", all));
    }

    private Response analyse(String id) {
        return post(ANALYST, path + "/documents/" + id + "/analysis", null);
    }

    private void startReview() {
        consent("CREDIT_BUREAU_CHECK", "GRANTED");
        assertThat(post(applicant, path + "/submit", null).status()).isEqualTo(204);
        assertThat(post(ANALYST, path + "/start-review", null).status()).isEqualTo(204);
    }

    private void consent(String purpose, String action) {
        assertThat(post(applicant, path + "/consents",
                "{\"purpose\": \"%s\", \"action\": \"%s\", \"noticeVersion\": \"1\"}".formatted(purpose, action))
                .status()).isEqualTo(201);
    }

    private Response upload(String token, String kind, byte[] file) {
        String boundary = "b-" + UUID.randomUUID();
        var body = new ByteArrayOutputStream();
        body.writeBytes(("--%s\r\nContent-Disposition: form-data; name=\"kind\"\r\n\r\n%s\r\n--%s\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"a.pdf\"\r\n\r\n")
                .formatted(boundary, kind, boundary).getBytes(StandardCharsets.UTF_8));
        body.writeBytes(file);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return send(token, "POST", path + "/documents", "multipart/form-data; boundary=" + boundary,
                HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
    }

}
