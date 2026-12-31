package com.waris.lending.loan.agent;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("lending.agents")
public record AgentLimits(@Positive int maxInputCharacters, @Positive int maxOutputTokens, @Positive long dailyTokens) {
}
