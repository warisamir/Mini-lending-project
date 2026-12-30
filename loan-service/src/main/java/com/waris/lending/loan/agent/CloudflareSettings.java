package com.waris.lending.loan.agent;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Account and token are empty when no AI model is used. */
@Validated
@ConfigurationProperties("lending.cloudflare")
record CloudflareSettings(@NotNull URI baseUrl, String accountId, String apiToken,
        @NotBlank String embeddingModel, @NotNull Duration timeout) {

    /** Keeps the token out of logs and error messages. */
    @Override
    public String toString() {
        return "CloudflareSettings[" + baseUrl + "]";
    }

}
