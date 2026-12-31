package com.waris.lending.loan.memo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.waris.lending.loan.agent.Agent;
import com.waris.lending.loan.agent.AgentId;
import com.waris.lending.loan.agent.AgentOutput;
import com.waris.lending.loan.agent.Numbers;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

/** A7: drafts a credit memo for the analyst from facts that Java found. It never suggests a decision. */
@Component
class MemoAgent implements Agent<MemoAgent.Input, MemoAgent.Output> {

    /** The analyst and the approver decide, so a memo may not even hint at a decision. */
    private static final Pattern DECISION = Pattern.compile(
            "(?i)\\b(?:approv|reject|recommend|sanction|guarantee|creditworth"
                    + "|declin(?:e|ed|ing) (?:the|this) (?:loan|application|request))\\w*");

    record Input(List<Fact> facts) {
    }

    record Point(@NotBlank @Size(max = 400) String text, @NotEmpty @Size(max = 6) List<@NotBlank String> citations) {
    }

    record Output(@NotNull @Size(max = 12) List<@NotNull @Valid Point> strengths,
            @NotNull @Size(max = 20) List<@NotNull @Valid Point> risks,
            @NotNull @Size(max = 20) List<@NotNull @Valid Point> questions,
            @NotBlank @Size(max = 700) String summary) implements AgentOutput {

        @Override
        public List<String> citations() {
            return points(strengths, risks, questions).flatMap(point -> stream(point.citations())).distinct().toList();
        }

        @SafeVarargs
        private static Stream<Point> points(List<Point>... lists) {
            return Stream.of(lists).flatMap(Output::stream).filter(point -> point != null);
        }

        private static <T> Stream<T> stream(List<T> list) {
            return list == null ? Stream.of() : list.stream();
        }

    }

    @Override
    public AgentId id() {
        return AgentId.CREDIT_MEMO;
    }

    @Override
    public String version() {
        return "4";
    }

    @Override
    public String model() {
        return LLAMA;
    }

    @Override
    public String instructions() {
        return """
                Draft a credit memo about one loan application for the analyst who will study it. The data is a list of
                facts, each with an id and a kind that our software gave it. GOOD speaks for the business, PLAIN is only a
                detail and CONCERN is a problem.
                strengths: what speaks for the business. Every strength cites at least one GOOD fact and never a CONCERN.
                If all policy rules are met, say so. If there is no GOOD fact, strengths is an empty list.
                risks: what could go wrong. Every CONCERN must be cited in a risk or in a question.
                questions: what the analyst should ask the applicant or check, above all about each concern.
                Each point is one or two short sentences in plain English and lists in "citations" the ids of the facts
                it uses. Put related concerns into one point and cite them all.
                summary: two to four sentences about the request and the most important strengths and concerns. Write it
                last.
                Use a number only if it is in a fact that the point cites, and write it the same way. Do not calculate.
                Do not guess at causes, and do not add knowledge about the industry. A missing or unread document means
                only that something still has to be checked. It says nothing about the applicant's honesty.
                Never say or hint whether the loan should be given, and never call the application good or bad. Do not
                use the words approve, reject, recommend, sanction or guarantee.""";
    }

    @Override
    public Class<Input> inputType() {
        return Input.class;
    }

    @Override
    public Class<Output> outputType() {
        return Output.class;
    }

    /** The applicant's own words could hold orders, so the model never gets them. Staff see them among the facts. */
    @Override
    public Input prepare(Input input) {
        return new Input(input.facts().stream().filter(fact -> !fact.id().equals(FactFinder.PURPOSE)).toList());
    }

    @Override
    public Set<String> sources(Input input) {
        return input.facts().stream().map(Fact::id).collect(Collectors.toSet());
    }

    @Override
    public List<String> problems(Input input, Output output) {
        List<String> problems = new ArrayList<>();
        Output.points(output.strengths(), output.risks(), output.questions())
                .forEach(point -> check(point.text(), input.facts().stream()
                        .filter(fact -> point.citations().contains(fact.id())).toList(), problems));
        check(output.summary(), input.facts(), problems);

        Set<String> good = input.facts().stream().filter(fact -> fact.kind() == Fact.Kind.GOOD).map(Fact::id)
                .collect(Collectors.toSet());
        if (output.strengths().stream().anyMatch(point -> Collections.disjoint(point.citations(), good))) {
            problems.add("gives a strength without a good fact");
        }
        Set<String> praised = Output.points(output.strengths()).flatMap(point -> point.citations().stream())
                .collect(Collectors.toSet());
        Set<String> raised = Output.points(output.risks(), output.questions())
                .flatMap(point -> point.citations().stream()).collect(Collectors.toSet());
        for (Fact fact : input.facts()) {
            if (fact.isConcern() && praised.contains(fact.id())) {
                problems.add("presents the concern " + fact.id() + " as a strength");
            }
            if (fact.isConcern() && !raised.contains(fact.id())) {
                problems.add("leaves out the concern " + fact.id());
            }
        }
        return problems;
    }

    @Override
    public String testSet() {
        return "agents/memo-cases.json";
    }

    private static void check(String text, List<Fact> facts, List<String> problems) {
        String known = facts.stream().map(Fact::text).collect(Collectors.joining(" "));
        Numbers.missing(text, known)
                .forEach(number -> problems.add("states " + number + ", which is not in the cited facts"));
        if (DECISION.matcher(text).find()) {
            problems.add("hints at a decision");
        }
    }

}
