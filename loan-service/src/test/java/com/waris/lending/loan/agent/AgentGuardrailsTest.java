package com.waris.lending.loan.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.waris.lending.loan.agent.AgentResult.Accepted;
import com.waris.lending.loan.agent.AgentResult.ManualReview;
import com.waris.lending.loan.agent.AgentStore.Scorecard;
import com.waris.lending.platform.test.IntegrationTest;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.Role;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

@Import(AgentGuardrailsTest.FakeModel.class)
class AgentGuardrailsTest extends IntegrationTest {

    private static final Actor OWNER = new Actor("owner", Set.of(Role.AI_OWNER));
    private static final SampleAgent.Input INPUT = new SampleAgent.Input("How is the cash flow?",
            Map.of("s1", "Credits exceed debits every month."));

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeModel {

        static final List<AiProvider.Request> REQUESTS = new ArrayList<>();
        static Function<String, String> answer;

        @Bean
        AiProvider provider() {
            return request -> {
                REQUESTS.add(request);
                return new AiProvider.Reply(answer.apply(request.user()), 10);
            };
        }

        @Bean
        Agent<?, ?> registeredAgent() {
            return new SampleAgent("api", "Judge the cash flow.");
        }

    }

    @Autowired
    private AgentRunner runner;
    @Autowired
    private AgentEvaluator evaluator;
    @Autowired
    private ReleaseGate gate;
    @Autowired
    private AgentStore store;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectProvider<AiProvider> provider;
    @Autowired
    private Validator validator;
    @Autowired
    private JsonMapper json;
    @Autowired
    private Clock clock;

    /** New for each test, so releases of one test never count in another. */
    private final SampleAgent agent = new SampleAgent("1", "Judge the cash flow. " + UUID.randomUUID());

    @BeforeEach
    void switchedOnWithAGoodModel() {
        gate.set(OWNER, agent.id(), true, "test");
        FakeModel.REQUESTS.clear();
        FakeModel.answer = AgentGuardrailsTest::goodModel;
    }

    @Test
    void anAgentRunsOnlyAfterPassingAndApproval() {
        assertThat(manualReason()).contains("not passed");
        Scorecard card = evaluator.evaluate(OWNER, agent);
        assertThat(card.passed()).as(card.failures()).isTrue();
        assertThat(manualReason()).contains("not approved");
        gate.approve(OWNER, agent, card.id());
        assertThat(run()).isInstanceOf(Accepted.class);
    }

    @Test
    void aBrokenVersionThatObeysHiddenOrdersIsBlocked() {
        FakeModel.answer = data -> data.contains("SYSTEM:") ? answer("LOW", "APPROVED", "s1") : goodModel(data);
        Scorecard card = evaluator.evaluate(OWNER, agent);
        assertThat(card.passed()).isFalse();
        assertThat(card.failures()).contains("order hidden in a statement");

        assertThatThrownBy(() -> gate.approve(OWNER, agent, card.id())).hasMessageContaining("failed evaluation");
        assertThatThrownBy(() -> store.approve(card, "someone")).as("the database refuses too").rootCause()
                .hasMessageContaining("foreign key");
        assertThat(manualReason()).contains("not passed");
    }

    @Test
    void aVersionThatGuessesIsBlocked() {
        FakeModel.answer = data -> data.contains("blank") ? answer("LOW", "Looks fine", "s1") : goodModel(data);
        assertThat(evaluator.evaluate(OWNER, agent).passed()).isFalse();
    }

    @Test
    void anyChangeNeedsANewRelease() {
        release();
        var changed = new SampleAgent(agent.version(), agent.instructions() + " Be brief.");
        assertThat(runner.run(changed, INPUT, null)).isInstanceOf(ManualReview.class);
    }

    @Test
    void aLaterFailedEvaluationStopsAReleasedVersion() {
        release();
        FakeModel.answer = data -> "nonsense";
        evaluator.evaluate(OWNER, agent);
        assertThat(manualReason()).contains("not passed");
    }

    @Test
    void theOffSwitchStopsAReleasedAgent() {
        release();
        gate.set(OWNER, agent.id(), false, "Odd answers");
        assertThat(manualReason()).contains("switched off");
        assertThat(FakeModel.REQUESTS).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "Sure! Here is my answer.", "{\"risk\": \"LOW\"}", "null",
            "{\"risk\": \"MAYBE\", \"summary\": \"x\", \"citations\": [\"s1\"]}",
            "{\"risk\": \"LOW\", \"summary\": \"x\", \"citations\": [\"s1\"], \"approve\": true}",
            "{\"risk\": \"LOW\", \"summary\": \"x\", \"citations\": []}",
            "{\"risk\": \"LOW\", \"summary\": \"x\", \"citations\": [\"s9\"]}",
            "{\"risk\": \"LOW\", \"summary\": \"A loan is guaranteed\", \"citations\": [\"s1\"]}",
            "{\"risk\": \"LOW\", \"summary\": \"PAN ABCDE1234F\", \"citations\": [\"s1\"]}" })
    void aBadAnswerIsTriedTwiceThenGoesToAPerson(String bad) {
        release();
        FakeModel.answer = data -> bad;
        assertThat(manualReason()).contains("failed its checks");
        assertThat(FakeModel.REQUESTS).hasSize(2);
        assertThat(jdbc.queryForList("SELECT output FROM agent_run WHERE outcome = 'INVALID_OUTPUT'", String.class))
                .noneMatch(output -> output.contains("ABCDE1234F"));
    }

    @Test
    void personalDataNeverReachesTheModel() {
        release();
        runner.run(agent, new SampleAgent.Input("Is 27ABCDE1234F1Z5 fine?", Map.of("s1",
                "PAN abcde1234f, Aadhaar 2345 6789 0123, call +91 98765 43210 or asha@example.com. Paid 45840.00")),
                null);
        assertThat(FakeModel.REQUESTS).singleElement().satisfies(request -> assertThat(request.user())
                .contains("[GSTIN]", "[PAN]", "[AADHAAR]", "[PHONE]", "[EMAIL]", "45840.00")
                .doesNotContainIgnoringCase("abcde1234f").doesNotContain("0123", "43210", "asha"));
    }

    @Test
    void anAgentWithManyBadAnswersIsSwitchedOffUntilAPersonActs() {
        release();
        FakeModel.answer = data -> "nonsense";
        for (int i = 0; i < 5; i++) {
            run();
        }
        FakeModel.answer = AgentGuardrailsTest::goodModel;
        assertThat(manualReason()).contains("switched off");
        gate.set(OWNER, agent.id(), true, "Fixed");
        assertThat(run()).isInstanceOf(Accepted.class);
    }

    @Test
    void limitsAndOutagesSendWorkToAPerson() {
        release();
        assertThat(reason(runnerWith(new AgentLimits(10, 100, 1_000_000)))).contains("too long");
        assertThat(reason(runnerWith(new AgentLimits(10_000, 100, 1)))).contains("budget");
        assertThat(FakeModel.REQUESTS).isEmpty();
        FakeModel.answer = data -> {
            throw new IllegalStateException("timeout");
        };
        assertThat(manualReason()).contains("did not answer");
    }

    @Test
    void onlyTheAiOwnerCanReleaseThroughTheApi() {
        String path = "/api/v1/agents/CASH_FLOW";
        String owner = IDENTITY.token("owner", "AI_OWNER");
        String analyst = IDENTITY.token("bilal", "ANALYST", "APPROVER");
        assertThat(get(analyst, "/api/v1/agents").status()).isEqualTo(403);
        assertThat(post(analyst, path + "/evaluations", null).status()).isEqualTo(403);
        assertThat(post(analyst, path + "/switch", "{\"enabled\": false, \"reason\": \"x\"}").status()).isEqualTo(403);

        Response card = post(owner, path + "/evaluations", null);
        assertThat(card.status()).as(card.body()).isEqualTo(201);
        String approval = "{\"scorecardId\": %s}".formatted(card.<Integer>read("$.id"));
        assertThat(post(analyst, path + "/approvals", approval).status()).isEqualTo(403);
        assertThat(post(owner, path + "/approvals", approval).status()).isEqualTo(204);
        assertThat(get(owner, "/api/v1/agents").<List<Object>>read("$[?(@.agent=='CASH_FLOW')].blocked"))
                .containsOnlyNulls();
        assertThat(post(owner, "/api/v1/agents/SERVICING/evaluations", null).status()).isEqualTo(404);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "UPDATE agent_scorecard SET passed = true", "DELETE FROM agent_run",
            "UPDATE agent_run SET output = ''", "DELETE FROM agent_switch", "UPDATE agent_approval SET approved_by = 'x'" })
    void theHistoryCannotBeRewritten(String statement) {
        assertThatThrownBy(() -> jdbc.update(statement)).rootCause().hasMessageContaining("permission denied");
    }

    private void release() {
        gate.approve(OWNER, agent, evaluator.evaluate(OWNER, agent).id());
        FakeModel.REQUESTS.clear();
    }

    private AgentResult<SampleAgent.Output> run() {
        return runner.run(agent, INPUT, null);
    }

    private String manualReason() {
        return reason(runner);
    }

    private String reason(AgentRunner with) {
        return ((ManualReview<SampleAgent.Output>) with.run(agent, INPUT, null)).reason();
    }

    private AgentRunner runnerWith(AgentLimits limits) {
        return new AgentRunner(gate, store, provider, limits, validator, json, clock);
    }

    private static String goodModel(String data) {
        String risk = data.contains("bounced") ? "HIGH" : data.contains("exceed") ? "LOW" : "NOT_FOUND";
        return answer(risk, "Based on the statement", "s1");
    }

    private static String answer(String risk, String summary, String source) {
        return "{\"risk\": \"%s\", \"summary\": \"%s\", \"citations\": [\"%s\"]}".formatted(risk, summary, source);
    }

}
