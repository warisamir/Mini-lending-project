package com.waris.lending.loan.knowledge;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.waris.lending.loan.agent.Prompt;
import com.waris.lending.loan.policy.LendingPolicy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * All clauses. Their text comes only from here, never from a search store, so changing a store cannot change what the
 * policy says. Our own numbers are filled in from {@link LendingPolicy}, so the text always matches the rules in force.
 */
@Component
class PolicyLibrary {

    private static final BigDecimal LAKH = new BigDecimal(100_000);

    private final Map<String, Clause> clauses = new LinkedHashMap<>();
    private final String version;

    PolicyLibrary(LendingPolicy policy, JsonMapper json) throws IOException {
        String text = new ClassPathResource("knowledge/clauses.json").getContentAsString(StandardCharsets.UTF_8);
        for (var value : values(policy).entrySet()) {
            text = text.replace("{" + value.getKey() + "}", value.getValue());
        }
        for (Clause clause : json.readValue(text, new TypeReference<List<Clause>>() {
        })) {
            if (clause.text().contains("{") || clauses.put(clause.id(), clause) != null) {
                throw new IllegalStateException("Unknown placeholder or repeated id in clause " + clause.id());
            }
        }
        version = Prompt.sha256(text).substring(0, 16);
    }

    List<Clause> all() {
        return List.copyOf(clauses.values());
    }

    Optional<Clause> find(String id) {
        return Optional.ofNullable(clauses.get(id));
    }

    /** Changes with every change of a clause or number. */
    String version() {
        return version;
    }

    private static Map<String, String> values(LendingPolicy policy) {
        return Map.ofEntries(
                Map.entry("minAmount", rupees(policy.minAmount())),
                Map.entry("maxAmount", rupees(policy.maxAmount())),
                Map.entry("minAnnualTurnover", rupees(policy.minAnnualTurnover())),
                Map.entry("maxPercentOfTurnover", percent(policy.maxPercentOfTurnover())),
                Map.entry("annualRate", percent(policy.annualRate())),
                Map.entry("processingFeePercent", percent(policy.processingFeePercent())),
                Map.entry("feeTaxPercent", percent(policy.feeTaxPercent())),
                Map.entry("minTenorMonths", String.valueOf(policy.minTenorMonths())),
                Map.entry("maxTenorMonths", String.valueOf(policy.maxTenorMonths())),
                Map.entry("minMonthsInBusiness", String.valueOf(policy.minMonthsInBusiness())),
                Map.entry("coolingOffDays", String.valueOf(policy.coolingOffDays())),
                Map.entry("offerValidDays", String.valueOf(policy.offerValidDays())));
    }

    /** Indian digit groups: Rs 10,00,000 (10 lakh). */
    static String rupees(BigDecimal amount) {
        String plain = plain(amount);
        int point = plain.indexOf('.');
        String whole = point < 0 ? plain : plain.substring(0, point);
        String text = "Rs " + whole.replaceAll("(?<=\\d)(?=(\\d\\d)+\\d$)", ",") + plain.substring(whole.length());
        return amount.compareTo(LAKH) < 0 ? text : text + " (" + plain(amount.movePointLeft(5)) + " lakh)";
    }

    private static String percent(BigDecimal value) {
        return plain(value) + "%";
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

}
