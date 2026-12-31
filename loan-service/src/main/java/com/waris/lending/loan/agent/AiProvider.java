package com.waris.lending.loan.agent;

import java.util.Map;

/** The model behind the agents. An adapter must set a timeout and must not log the text. */
public interface AiProvider {

    /** {@code schema} is the JSON schema of the answer. A model may ignore it, so the answer is still checked. */
    record Request(String model, String system, String user, Map<String, Object> schema, int maxOutputTokens) {
    }

    record Reply(String text, int tokens) {
    }

    Reply complete(Request request);

}
