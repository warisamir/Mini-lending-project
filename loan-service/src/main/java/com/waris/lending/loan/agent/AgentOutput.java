package com.waris.lending.loan.agent;

import java.util.List;

/** What an agent may answer with: a record with validation annotations. Unknown fields are refused. */
public interface AgentOutput {

    /** Ids of the sources used. Each must be one that the agent was given. */
    List<String> citations();

}
