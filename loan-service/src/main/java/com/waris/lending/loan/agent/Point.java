package com.waris.lending.loan.agent;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.waris.lending.loan.shared.Fact;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** One statement of an agent that writes about facts, with the ids of the facts it rests on. */
public record Point(@NotBlank @Size(max = 400) String text, @NotEmpty @Size(max = 6) List<@NotBlank String> citations) {

    /** People decide, so an agent may not even hint at a decision. */
    private static final Pattern DECISION = Pattern.compile(
            "(?i)\\b(?:approv|reject|recommend|sanction|guarantee|creditworth"
                    + "|declin(?:e|ed|ing) (?:the|this) (?:loan|application|request))\\w*");

    /** Adds what is wrong with this point, given all facts that the agent had. */
    public void check(List<Fact> facts, List<String> problems) {
        check(text, facts.stream().filter(fact -> citations.contains(fact.id())).toList(), problems);
    }

    /** Adds what is wrong with a text that may rest only on these facts. */
    public static void check(String text, List<Fact> facts, List<String> problems) {
        String known = facts.stream().map(Fact::text).collect(Collectors.joining(" "));
        Numbers.missing(text, known)
                .forEach(number -> problems.add("states " + number + ", which is not in the cited facts"));
        if (DECISION.matcher(text).find()) {
            problems.add("hints at a decision");
        }
    }

}
