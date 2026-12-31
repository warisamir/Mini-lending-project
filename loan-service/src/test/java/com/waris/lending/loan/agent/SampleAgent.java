package com.waris.lending.loan.agent;

import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record SampleAgent(AgentId id, String version, String instructions)
        implements Agent<SampleAgent.Input, SampleAgent.Output> {

    SampleAgent(String version, String instructions) {
        this(AgentId.CASH_FLOW, version, instructions);
    }

    enum Risk {
        LOW,
        HIGH,
        NOT_FOUND
    }

    record Input(String question, Map<String, String> sources) {
    }

    record Output(@NotNull Risk risk, @NotBlank @Size(max = 200) String summary, List<String> citations)
            implements AgentOutput {

        @Override
        public boolean hasAnswer() {
            return risk != Risk.NOT_FOUND;
        }

    }

    @Override
    public String model() {
        return "test-model";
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
        return input.sources().keySet();
    }

    @Override
    public List<String> problems(Input input, Output output) {
        return output.summary().contains("guaranteed") ? List.of("makes a promise") : List.of();
    }

    @Override
    public String testSet() {
        return "agents/sample-cases.json";
    }

}
