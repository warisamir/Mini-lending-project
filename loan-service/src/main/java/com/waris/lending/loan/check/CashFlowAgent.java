package com.waris.lending.loan.check;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.waris.lending.loan.agent.Agent;
import com.waris.lending.loan.agent.AgentId;
import com.waris.lending.loan.agent.AgentOutput;
import com.waris.lending.loan.agent.Point;
import com.waris.lending.loan.shared.Fact;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

/** A4: explains the figures of {@link CashFlow} and suggests questions. It sees no transaction and no name. */
@Component
class CashFlowAgent implements Agent<CashFlowAgent.Input, CashFlowAgent.Output> {

    record Input(List<Fact> facts) {
    }

    record Output(@NotNull @Size(max = 10) List<@NotNull @Valid Point> findings,
            @NotNull @Size(max = 10) List<@NotNull @Valid Point> questions,
            @NotBlank @Size(max = 500) String summary) implements AgentOutput {

        @Override
        public List<String> citations() {
            return points().map(Point::citations).filter(ids -> ids != null).flatMap(List::stream).distinct().toList();
        }

        @Override
        public boolean hasAnswer() {
            return points().findAny().isPresent();
        }

        private Stream<Point> points() {
            return Stream.of(findings, questions).filter(list -> list != null).flatMap(List::stream)
                    .filter(point -> point != null);
        }

    }

    @Override
    public AgentId id() {
        return AgentId.CASH_FLOW;
    }

    @Override
    public String version() {
        return "1";
    }

    @Override
    public String model() {
        return LLAMA;
    }

    @Override
    public String instructions() {
        return """
                Explain the cash flow of one business to the analyst who studies its loan application. The data is a list
                of facts from its bank statement, each with an id and a kind that our software gave it. GOOD speaks for
                the business, PLAIN is only a detail and CONCERN is a problem.
                findings: what the figures show. Every finding cites at least one GOOD or CONCERN fact, and may add PLAIN
                facts that belong to it. If there is no GOOD and no CONCERN fact, findings is an empty list.
                questions: what the analyst should ask the applicant, above all about each concern.
                Every CONCERN must be cited in a finding or in a question.
                Each point is one or two short sentences in plain English and lists in "citations" the ids of the facts
                it uses.
                summary: one to three sentences with the most important points. Write it last.
                Use a number only if it is in a fact that the point cites, and write it the same way. Do not calculate.
                Do not guess at causes, and do not add knowledge about the industry. Ask instead. A problem in the
                figures says nothing about the honesty of the applicant.
                Never say or hint whether the loan should be given or can be repaid. Do not use the words approve,
                reject, recommend, sanction or guarantee.""";
    }

    @Override
    public Class<Input> inputType() {
        return Input.class;
    }

    @Override
    public Class<Output> outputType() {
        return Output.class;
    }

    @Override
    public Set<String> sources(Input input) {
        return input.facts().stream().map(Fact::id).collect(Collectors.toSet());
    }

    @Override
    public List<String> problems(Input input, Output output) {
        List<String> problems = new ArrayList<>();
        output.points().forEach(point -> point.check(input.facts(), problems));
        Point.check(output.summary(), input.facts(), problems);
        Set<String> notable = input.facts().stream().filter(fact -> fact.kind() != Fact.Kind.PLAIN).map(Fact::id)
                .collect(Collectors.toSet());
        if (output.findings().stream().anyMatch(point -> point.citations().stream().noneMatch(notable::contains))) {
            problems.add("gives a finding that rests on details only");
        }
        List<String> raised = output.citations();
        input.facts().stream().filter(fact -> fact.isConcern() && !raised.contains(fact.id()))
                .forEach(fact -> problems.add("leaves out the concern " + fact.id()));
        return problems;
    }

    @Override
    public String testSet() {
        return "agents/cash-flow-cases.json";
    }

}
