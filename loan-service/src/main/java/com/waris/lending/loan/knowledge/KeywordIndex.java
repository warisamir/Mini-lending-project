package com.waris.lending.loan.knowledge;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Finds clauses by their words, in RustSearch. */
@Component
class KeywordIndex {

    private static final String INDEX = "/lending-policy";
    private static final Map<String, Object> ENGLISH = Map.of("type", "text", "analyzer", "english");

    private final RestClient http;
    private final JsonMapper json;

    KeywordIndex(KnowledgeSettings settings, JsonMapper json) {
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2)).build());
        requests.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(requests).baseUrl(settings.searchUrl()).build();
        this.json = json;
    }

    boolean holds(String version, int clauses) {
        try {
            return post("/_count", Map.of("query", ofVersion(version))).path("count").asInt() == clauses;
        } catch (HttpClientErrorException.NotFound ex) {
            return false;
        }
    }

    void replace(String version, List<Clause> clauses) {
        http.delete().uri(INDEX).retrieve().onStatus(status -> status == HttpStatus.NOT_FOUND, (request, response) -> {
        }).toBodilessEntity();
        http.put().uri(INDEX).contentType(MediaType.APPLICATION_JSON).body(Map.of(
                "settings", Map.of("number_of_replicas", 0),
                "mappings", Map.of("dynamic", "strict", "properties",
                        Map.of("version", Map.of("type", "keyword"), "title", ENGLISH, "text", ENGLISH))))
                .retrieve().toBodilessEntity();
        var lines = new StringBuilder();
        for (Clause clause : clauses) {
            lines.append(json.writeValueAsString(Map.of("index", Map.of("_id", clause.id())))).append('\n')
                    .append(json.writeValueAsString(
                            Map.of("version", version, "title", clause.title(), "text", clause.text())))
                    .append('\n');
        }
        JsonNode result = http.post().uri(INDEX + "/_bulk?refresh=true")
                .contentType(MediaType.parseMediaType("application/x-ndjson"))
                .body(lines.toString().getBytes(StandardCharsets.UTF_8)).retrieve().body(JsonNode.class);
        if (result == null || result.path("errors").asBoolean(true)) {
            throw new IllegalStateException("RustSearch did not store every clause");
        }
    }

    /** Ids of the best clauses, best first. */
    List<String> search(String version, String question, int limit) {
        JsonNode result = post("/_search", Map.of("size", limit, "_source", false, "query", Map.of("bool", Map.of(
                "filter", List.of(ofVersion(version)),
                "should", List.of(Map.of("match", Map.of("title", Map.of("query", question, "boost", 2))),
                        Map.of("match", Map.of("text", question))),
                "minimum_should_match", 1))));
        List<String> ids = new ArrayList<>();
        result.at("/hits/hits").forEach(hit -> ids.add(hit.path("_id").asString()));
        return ids;
    }

    private JsonNode post(String path, Map<String, Object> body) {
        return http.post().uri(INDEX + path).contentType(MediaType.APPLICATION_JSON).body(body).retrieve()
                .requiredBody(JsonNode.class);
    }

    private static Map<String, Object> ofVersion(String version) {
        return Map.of("term", Map.of("version", version));
    }

}
