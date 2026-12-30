package com.waris.lending.loan.agent;

/** The model behind the agents. An adapter must set a timeout and must not log the text. */
public interface AiProvider {

    record Request(String model, String system, String user, int maxOutputTokens) {
    }

    record Reply(String text, int tokens) {
    }

    Reply complete(Request request);

}
