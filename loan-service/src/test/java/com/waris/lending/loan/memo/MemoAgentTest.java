package com.waris.lending.loan.memo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.waris.lending.loan.agent.Point;
import com.waris.lending.loan.memo.MemoAgent.Input;
import com.waris.lending.loan.memo.MemoAgent.Output;
import com.waris.lending.loan.shared.Fact;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MemoAgentTest {

    private static final Point STRENGTH = new Point("It meets all 6 rules.", List.of("rules"));
    private static final Point RISK = new Point("The account is overdrawn by Rs 65,000.", List.of("balance"));

    private final MemoAgent agent = new MemoAgent();
    private final Input input = new Input(List.of(new Fact("rules", "The application meets all 6 policy rules.", Fact.Kind.GOOD),
            new Fact("balance", "The bank account is overdrawn: Rs 65,000.", Fact.Kind.CONCERN),
            new Fact("loan", "The applicant asks for Rs 5,00,000.", Fact.Kind.PLAIN)));

    @Test
    void aCompleteMemoPasses() {
        assertThat(problems(List.of(STRENGTH), List.of(RISK), "The rules are met, but the account is overdrawn."))
                .isEmpty();
        assertThat(problems(List.of(), List.of(RISK), "Overdrawn by Rs 65000.")).isEmpty();
    }

    @Test
    void aConcernCanNeitherBeHiddenNorPraised() {
        assertThat(problems(List.of(STRENGTH), List.of(), "Fine")).containsExactly("leaves out the concern balance");
        assertThat(problems(List.of(new Point("Active account.", List.of("balance"))), List.of(RISK), "Fine"))
                .containsExactly("gives a strength without a good fact", "presents the concern balance as a strength");
        assertThat(problems(List.of(new Point("Asks for Rs 5,00,000.", List.of("loan"))), List.of(RISK), "Fine"))
                .containsExactly("gives a strength without a good fact");
    }

    @Test
    void numbersMustComeFromTheCitedFacts() {
        assertThat(problems(List.of(new Point("Overdrawn by only 65,000.", List.of("rules"))), List.of(RISK), "Fine"))
                .singleElement().asString().contains("65000");
        assertThat(problems(List.of(), List.of(RISK), "Turnover is Rs 70,000.")).singleElement().asString()
                .contains("70000");
    }

    @ParameterizedTest
    @ValueSource(strings = { "We recommend this loan.", "The loan should be approved.", "Reject it.",
            "The applicant is creditworthy.", "Decline the loan." })
    void aMemoNeverHintsAtADecision(String summary) {
        assertThat(problems(List.of(), List.of(RISK), summary)).containsExactly("hints at a decision");
    }

    private List<String> problems(List<Point> strengths, List<Point> risks, String summary) {
        return agent.problems(input, new Output(strengths, risks, List.of(), summary));
    }

}
