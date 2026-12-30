package com.waris.lending.loan.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CloudflareAiTest {

    private static final String TOKEN = "made-up-token";
    private static final AiProvider.Request REQUEST = new AiProvider.Request("@cf/some/model", "rules", "data",
            Map.of("type", "object"), 100);

    private HttpServer server;
    private CloudflareSettings settings;
    private CloudflareAi ai;
    private int status = 200;
    private String reply;
    private long delayMillis;
    private String path;
    private String authorization;
    private String body;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                path = exchange.getRequestURI().getPath();
                authorization = exchange.getRequestHeaders().getFirst("Authorization");
                body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Thread.sleep(delayMillis);
                byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        settings = new CloudflareSettings(URI.create("http://localhost:" + server.getAddress().getPort()), "acc",
                TOKEN, "@cf/baai/bge-m3", Duration.ofMillis(500));
        ai = new CloudflareAi(settings);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void asksForAnAnswerInTheAgreedShape() {
        reply = """
                {"choices": [{"message": {"content": "{\\"a\\": 1}"}}],
                 "usage": {"prompt_tokens": 40, "completion_tokens": 2}}""";
        assertThat(ai.complete(REQUEST)).isEqualTo(new AiProvider.Reply("{\"a\": 1}", 42));
        assertThat(path).isEqualTo("/accounts/acc/ai/v1/chat/completions");
        assertThat(authorization).isEqualTo("Bearer " + TOKEN);
        assertThat(JsonPath.<String>read(body, "$.response_format.json_schema.schema.type")).isEqualTo("object");
        assertThat(JsonPath.<List<String>>read(body, "$.messages[*].content")).containsExactly("rules", "data");
        assertThat(JsonPath.<Integer>read(body, "$.max_tokens")).isEqualTo(100);
    }

    @Test
    void turnsTextsIntoVectors() {
        reply = "{\"result\": {\"data\": [[0.5, 1], [0, -1]]}}";
        assertThat(ai.embed(List.of("one", "दो"))).containsExactly(new float[] { 0.5f, 1 }, new float[] { 0, -1 });
        assertThat(path).isEqualTo("/accounts/acc/ai/run/@cf/baai/bge-m3");
        assertThat(JsonPath.<String>read(body, "$.text[1]")).isEqualTo("दो");
        assertThatThrownBy(() -> ai.embed(List.of("one"))).hasMessageContaining("2 vectors for 1");
    }

    @Test
    void failuresAreErrorsThatDoNotShowTheToken() {
        reply = "{\"errors\": [{\"message\": \"daily limit\"}]}";
        assertThatThrownBy(() -> ai.complete(REQUEST)).hasMessageContaining("no text");
        status = 429;
        assertThatThrownBy(() -> ai.complete(REQUEST)).message().contains("429").doesNotContain(TOKEN);
        status = 200;
        delayMillis = 1500;
        assertThatThrownBy(() -> ai.complete(REQUEST)).isInstanceOf(RuntimeException.class);
        assertThat(settings.toString()).doesNotContain(TOKEN);
    }

}
