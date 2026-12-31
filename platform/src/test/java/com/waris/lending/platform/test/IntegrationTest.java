package com.waris.lending.platform.test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Runs a service over HTTP against Kafka and PostgreSQL, prepared by the same bootstrap job as docker-compose.yml, so the
 * tests meet the real database users and permissions.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTest {

    protected static final TestIdentityProvider IDENTITY = new TestIdentityProvider();
    private static final String OWNER_PASSWORD = UUID.randomUUID().toString();
    private static final String APP_PASSWORD = UUID.randomUUID().toString();
    private static final String DOCUMENT_KEY = (UUID.randomUUID() + "" + UUID.randomUUID()).replace("-", "");
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.3.1");
    private static final PostgreSQLContainer POSTGRES = startContainers();

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("DB_HOST", POSTGRES::getHost);
        registry.add("DB_PORT", POSTGRES::getFirstMappedPort);
        registry.add("KAFKA_BOOTSTRAP_SERVERS", KAFKA::getBootstrapServers);
        registry.add("B2B_LENDING_APP_PASSWORD", () -> APP_PASSWORD);
        registry.add("B2B_PAYMENT_APP_PASSWORD", () -> APP_PASSWORD);
        registry.add("B2B_KNOWLEDGE_PASSWORD", () -> APP_PASSWORD);
        registry.add("DOCUMENT_KEY", () -> DOCUMENT_KEY);
        registry.add("OIDC_ISSUER_URI", IDENTITY::issuer);
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.url", () -> "${spring.datasource.url}");
        registry.add("spring.flyway.user", () -> "${test.database-owner}");
        registry.add("spring.flyway.password", () -> OWNER_PASSWORD);
    }

    private static PostgreSQLContainer startContainers() {
        var image = DockerImageName.parse("pgvector/pgvector:0.8.7-pg18-trixie").asCompatibleSubstituteFor("postgres");
        var container = new PostgreSQLContainer(image)
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../infra/postgres")), "/bootstrap")
                .withEnv("B2B_LENDING_OWNER_PASSWORD", OWNER_PASSWORD)
                .withEnv("B2B_LENDING_APP_PASSWORD", APP_PASSWORD)
                .withEnv("B2B_PAYMENT_OWNER_PASSWORD", OWNER_PASSWORD)
                .withEnv("B2B_PAYMENT_APP_PASSWORD", APP_PASSWORD)
                .withEnv("B2B_KNOWLEDGE_PASSWORD", APP_PASSWORD)
                .withEnv("KEYCLOAK_DB_PASSWORD", UUID.randomUUID().toString());
        Startables.deepStart(KAFKA, container).join();
        try {
            ExecResult result = container.execInContainer("sh", "-c",
                    "PGUSER=$POSTGRES_USER PGDATABASE=$POSTGRES_DB bash /bootstrap/bootstrap.sh");
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("Bootstrap failed: " + result.getStderr());
            }
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
        return container;
    }

    protected record Response(int status, String body) {

        public <T> T read(String path) {
            return JsonPath.read(body, path);
        }

    }

    protected Response get(String token, String path) {
        return send(token, "GET", path, null);
    }

    protected Response post(String token, String path, String json) {
        return send(token, "POST", path, json);
    }

    protected Response send(String token, String method, String path, String json) {
        return json == null ? send(token, method, path, null, HttpRequest.BodyPublishers.noBody())
                : send(token, method, path, "application/json", HttpRequest.BodyPublishers.ofString(json));
    }

    protected Response send(String token, String method, String path, String contentType,
            HttpRequest.BodyPublisher body) {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).method(method, body);
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try {
            var response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

}
