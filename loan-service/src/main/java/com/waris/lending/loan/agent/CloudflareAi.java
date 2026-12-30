package com.waris.lending.loan.agent;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * Cloudflare Workers AI. It may process data outside India, so it is only for made-up and public data, never for a real
 * borrower's.
 */
@Component
@ConditionalOnProperty(name = "lending.ai.provider", havingValue = "cloudflare")
class CloudflareAi implements AiProvider, Embeddings {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    private final RestClient http;
    private final String embeddingModel;

    CloudflareAi(CloudflareSettings settings) {
        Assert.hasText(settings.accountId(), "CLOUDFLARE_ACCOUNT_ID is not set");
        Assert.hasText(settings.apiToken(), "CLOUDFLARE_API_TOKEN is not set");
        var requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requests.setReadTimeout(settings.timeout());
        http = RestClient.builder().requestFactory(requests)
                .baseUrl(settings.baseUrl() + "/accounts/" + settings.accountId() + "/ai")
                .defaultHeaders(headers -> headers.setBearerAuth(settings.apiToken())).build();
        embeddingModel = settings.embeddingModel();
    }

    @Override
    public Reply complete(Request request) {
        JsonNode reply = post("/v1/chat/completions", Map.of(
                "model", request.model(),
                "messages", List.of(Map.of("role", "system", "content", request.system()),
                        Map.of("role", "user", "content", request.user())),
                "max_tokens", request.maxOutputTokens(),
                "temperature", 0,
                "response_format", Map.of("type", "json_schema", "json_schema",
                        Map.of("name", "answer", "schema", request.schema()))));
        JsonNode text = reply.at("/choices/0/message/content");
        if (!text.isString()) {
            throw new IllegalStateException("The model returned no text");
        }
        return new Reply(text.stringValue(), reply.at("/usage/prompt_tokens").asInt(0)
                + reply.at("/usage/completion_tokens").asInt(0));
    }

    @Override
    public String model() {
        return embeddingModel;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        JsonNode data = post("/run/" + embeddingModel, Map.of("text", texts)).at("/result/data");
        if (data.size() != texts.size()) {
            throw new IllegalStateException(
                    "The model returned " + data.size() + " vectors for " + texts.size() + " texts");
        }
        List<float[]> vectors = new ArrayList<>();
        for (JsonNode row : data) {
            float[] vector = new float[row.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = row.get(i).floatValue();
            }
            vectors.add(vector);
        }
        return vectors;
    }

    private JsonNode post(String path, Map<String, Object> body) {
        JsonNode reply = http.post().uri(path).body(body).retrieve().body(JsonNode.class);
        if (reply == null) {
            throw new IllegalStateException("Empty reply");
        }
        return reply;
    }

}
