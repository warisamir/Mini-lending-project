package com.waris.lending.loan.knowledge;

import java.net.URI;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("lending.knowledge")
record KnowledgeSettings(@NotNull URI searchUrl, @NotBlank String databaseUrl, @NotBlank String databaseUser,
        @NotBlank String databasePassword) {

    /** Keeps the password out of logs and error messages. */
    @Override
    public String toString() {
        return "KnowledgeSettings[" + searchUrl + ", " + databaseUrl + "]";
    }

}
