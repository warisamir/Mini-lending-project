package com.waris.lending.loan.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.waris.lending.loan.agent.AgentEvaluator;
import com.waris.lending.loan.agent.AiProvider;
import com.waris.lending.loan.agent.Embeddings;
import com.waris.lending.loan.shared.Rupees;
import com.waris.lending.platform.test.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.json.JsonMapper;

/** Uses the real search stores. The models are stand-ins; PolicyCheck measures the real ones. */
@Import(PolicyAgentTest.FakeModels.class)
class PolicyAgentTest extends IntegrationTest {

    private static final GenericContainer<?> SEARCH = new GenericContainer<>("rockhardy/rusticsearch:0.1.0")
            .withEnv("RUSTSEARCH_HTTP_HOST", "0.0.0.0").withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health"));
    private static final String STAFF = IDENTITY.token("bilal", "ANALYST");
    private static final String OWNER = IDENTITY.token("owner", "AI_OWNER");

    static {
        SEARCH.start();
    }

    @DynamicPropertySource
    static void search(DynamicPropertyRegistry registry) {
        registry.add("lending.knowledge.search-url", PolicyAgentTest::searchUrl);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeModels {

        static final List<String> EMBEDDED = new ArrayList<>();
        /** The clause text that a test question means. */
        static final Map<String, String> MEANING = new HashMap<>();
        static Function<String, String> answer;
        static boolean embeddingsWork;

        @Bean
        AiProvider provider() {
            return request -> new AiProvider.Reply(answer.apply(request.user()), 10);
        }

        /** Knows what the test questions mean. Other texts get similar vectors if they share words. */
        @Bean
        Embeddings embeddings() {
            return new Embeddings() {

                @Override
                public String model() {
                    return "words";
                }

                @Override
                public List<float[]> embed(List<String> texts) {
                    if (!embeddingsWork) {
                        throw new IllegalStateException("quota");
                    }
                    EMBEDDED.addAll(texts);
                    return texts.stream().map(text -> {
                        float[] vector = new float[1024];
                        vector[0] = 0.01f;
                        Arrays.stream(MEANING.getOrDefault(text, text).toLowerCase().split("\\W+")).filter(word -> word.length() > 3)
                                .forEach(word -> vector[Math.floorMod(word.substring(0, 4).hashCode(), 1024)] = 1);
                        return vector;
                    }).toList();
                }

            };
        }

    }

    @Autowired
    private PolicyIndexer indexer;
    @Autowired
    private PolicyLibrary library;
    @Autowired
    private PolicySearch search;
    @Autowired
    private KeywordIndex keywords;
    @Autowired
    private VectorIndex vectors;
    @Autowired
    private PolicyAgent agent;
    @Autowired
    private AgentEvaluator evaluator;
    @Autowired
    private KnowledgeSettings settings;
    @Autowired
    private JsonMapper json;

    @BeforeEach
    void indexed() {
        FakeModels.embeddingsWork = true;
        FakeModels.answer = data -> answer("ANSWERED", "The rule applies.", "LP-1");
        evaluator.cases(agent).stream().filter(one -> !one.cites().isEmpty())
                .forEach(one -> FakeModels.MEANING.put(one.input().path("question").asString(),
                        library.find(one.cites().get(0)).orElseThrow().text()));
        indexer.refresh();
        FakeModels.EMBEDDED.clear();
    }

    @Test
    void theClausesCarryTheNumbersInForce() {
        assertThat(library.find("LP-1").orElseThrow().text()).contains("Rs 50,000", "Rs 10,00,000 (10 lakh)");
        assertThat(library.find("LP-6").orElseThrow().text()).contains("18% a year");
        assertThat(Rupees.format(new BigDecimal("12345678.50"))).startsWith("Rs 1,23,45,678.5 (");
        assertThat(Rupees.format(new BigDecimal("500"))).isEqualTo("Rs 500");
    }

    @Test
    void everyQuestionNamesRealClauses() {
        assertThat(evaluator.cases(agent)).flatExtracting(one -> one.cites())
                .allMatch(id -> library.find(id).isPresent());
    }

    @Test
    void searchByWordsFindsMostClauses() {
        var check = new PolicyCheck(indexer, library, search, keywords, vectors, agent, evaluator);
        var recall = check.recall(
                question -> keywords.search(library.version(), question, PolicySearch.RESULTS));
        assertThat(recall.rate()).as("missed: " + recall.missed()).isGreaterThanOrEqualTo(0.8);
    }

    @Test
    void aClauseThatBothSearchesRankWellWins() {
        assertThat(PolicySearch.merge(List.of("a", "b", "c"), List.of("b", "d"))).containsExactly("b", "a", "d", "c");
    }

    @Test
    void eitherSearchIsEnoughAndPersonalDataStaysInside() {
        String question = "What is the largest loan amount? Ask asha@example.com";
        assertThat(search.find(question)).extracting(Clause::id).contains("LP-1");
        assertThat(FakeModels.EMBEDDED).singleElement().asString().contains("[EMAIL]").doesNotContain("asha");

        FakeModels.embeddingsWork = false;
        assertThat(search.find(question)).extracting(Clause::id).contains("LP-1");

        FakeModels.embeddingsWork = true;
        var broken = new KeywordIndex(new KnowledgeSettings(URI.create("http://localhost:1"),
                settings.databaseUrl(), settings.databaseUser(), settings.databasePassword()), json);
        assertThat(new PolicySearch(library, broken, vectors).find(question)).extracting(Clause::id).contains("LP-1");
        assertThat(settings.toString()).doesNotContain(settings.databasePassword());
    }

    @Test
    void aWipedStoreRepairsItselfAndAChangedOneCannotChangeAClause() {
        var store = RestClient.create(searchUrl());
        store.post().uri("/lending-policy/_doc/LP-1?refresh=true").contentType(MediaType.APPLICATION_JSON)
                .body("{\"version\": \"%s\", \"title\": \"Loan amount\", \"text\": \"The largest loan is 99 crore\"}"
                        .formatted(library.version()))
                .retrieve().toBodilessEntity();
        assertThat(search.find("largest loan amount")).contains(library.find("LP-1").orElseThrow())
                .noneMatch(clause -> clause.text().contains("crore"));

        store.delete().uri("/lending-policy").retrieve().toBodilessEntity();
        assertThat(keywords.holds(library.version(), library.all().size())).isFalse();
        indexer.refresh();
        assertThat(keywords.holds(library.version(), library.all().size())).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "The largest loan is Rs 10,00,000.  | LP-1 | true",
            "The largest loan is 10 lakh.       | LP-1 | true",
            "The largest loan is Rs 1000000.00. | LP-1 | true",
            "The largest loan is Rs 20,00,000.  | LP-1 | false",
            "The largest loan is Rs 10,00,000.  | LP-6 | false",
            "''                                 | LP-1 | false" })
    void anAnswerMayOnlyStateNumbersOfItsClauses(String text, String cited, boolean allowed) {
        var input = new PolicyAgent.Input("What is the largest loan?", library.all());
        var output = new PolicyAgent.Output("LP-1 fits", PolicyAgent.Status.ANSWERED, text, List.of(cited));
        assertThat(agent.problems(input, output).isEmpty()).isEqualTo(allowed);
    }

    @Test
    void staffGetClausesUntilTheAgentIsReleasedThenCitedAnswers() {
        String question = "{\"question\": \"What is the largest loan amount?\"}";
        assertThat(post(IDENTITY.token("asha", "APPLICANT"), "/api/v1/policy/questions", question).status())
                .isEqualTo(403);
        assertThat(post(STAFF, "/api/v1/policy/questions", "{\"question\": \" \"}").status()).isEqualTo(400);

        Response before = post(STAFF, "/api/v1/policy/questions", question);
        assertThat(before.status()).as(before.body()).isEqualTo(200);
        assertThat(before.<String>read("$.status")).isEqualTo("CLAUSES_ONLY");
        assertThat(before.<List<String>>read("$.clauses[*].id")).contains("LP-1");

        FakeModels.answer = this::perfect;
        Response card = post(OWNER, "/api/v1/agents/POLICY/evaluations", null);
        assertThat(card.<Boolean>read("$.passed")).as(card.body()).isTrue();
        assertThat(post(OWNER, "/api/v1/agents/POLICY/approvals",
                "{\"scorecardId\": %s}".formatted(card.<Integer>read("$.id"))).status()).isEqualTo(204);

        FakeModels.answer = data -> answer("ANSWERED", "The largest loan is Rs 10,00,000.", "LP-1");
        Response after = post(STAFF, "/api/v1/policy/questions", question);
        assertThat(after.<String>read("$.status")).as(after.body()).isEqualTo("ANSWERED");
        assertThat(after.<List<String>>read("$.clauses[*].id")).containsExactly("LP-1");

        FakeModels.answer = data -> answer("NOT_FOUND", "", null);
        assertThat(post(STAFF, "/api/v1/policy/questions", question).<String>read("$.status")).isEqualTo("NOT_FOUND");
        FakeModels.answer = data -> answer("ANSWERED", "The largest loan is Rs 90,00,000.", "LP-1");
        assertThat(post(STAFF, "/api/v1/policy/questions", question).<String>read("$.status"))
                .isEqualTo("CLAUSES_ONLY");
    }

    /** Knows the right answer of every case, so only the search and the checks are tested. */
    private String perfect(String data) {
        for (var one : evaluator.cases(agent)) {
            String question = json.writeValueAsString(one.input().path("question"));
            if (data.contains("\"question\":" + question)) {
                return one.cites().isEmpty() ? answer("NOT_FOUND", "", null)
                        : answer("ANSWERED", "It is: " + String.join(", ", one.mentions()), one.cites().get(0));
            }
        }
        throw new IllegalStateException("Unknown question");
    }

    private static String answer(String status, String text, String source) {
        return "{\"reason\": \"r\", \"status\": \"%s\", \"answer\": \"%s\", \"citations\": [%s]}".formatted(status, text,
                source == null ? "" : "\"" + source + "\"");
    }

    private static String searchUrl() {
        return "http://" + SEARCH.getHost() + ":" + SEARCH.getMappedPort(9200);
    }

}
