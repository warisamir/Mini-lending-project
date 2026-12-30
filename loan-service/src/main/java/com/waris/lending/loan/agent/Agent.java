package com.waris.lending.loan.agent;

import java.util.List;
import java.util.Set;

/**
 * One AI agent. It has no tools: Java collects its input and checks its output, so it can neither fetch anything nor
 * change anything. Run it only through {@link AgentRunner}.
 */
public interface Agent<I, O extends AgentOutput> {

    AgentId id();

    String version();

    String model();

    String instructions();

    Class<I> inputType();

    Class<O> outputType();

    /** Completes a test case the way real work is prepared, for example with a search. */
    default I prepare(I input) {
        return input;
    }

    /** Ids of the sources in this input, the only ones the agent may cite. */
    Set<String> sources(I input);

    /** Rules of this agent that the output breaks. Empty if none. */
    List<String> problems(I input, O output);

    /** Classpath location of the fixed evaluation cases. */
    String testSet();

}
