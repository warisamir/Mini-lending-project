package com.waris.lending.loan;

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
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Runs the service over HTTP against PostgreSQL, prepared by the same bootstrap job as docker-compose.yml, so the
 * tests meet the real database users and permissions.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTest {

    protected static final TestIdentityProvider IDENTITY = new TestIdentityProvider();
    private static final String OWNER_PASSWORD = UUID.randomUUID().toString();
    private static final String APP_PASSWORD = UUID.randomUUID().toString();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final PostgreSQLContainer POSTGRES = startDatabase();

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getFirstMappedPort() + "/b2b_lending";
        registry.add("spring.datasource.url", () -> url);
        registry.add("B2B_LENDING_APP_PASSWORD", () -> APP_PASSWORD);
        registry.add("OIDC_ISSUER_URI", IDENTITY::issuer);
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.flyway.user", () -> "b2b_lending_owner");
        registry.add("spring.flyway.password", () -> OWNER_PASSWORD);
    }

    private static PostgreSQLContainer startDatabase() {
        var image = DockerImageName.parse("pgvector/pgvector:0.8.7-pg18-trixie").asCompatibleSubstituteFor("postgres");
        var container = new PostgreSQLContainer(image)
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../infra/postgres")), "/bootstrap")
                .withEnv("B2B_LENDING_OWNER_PASSWORD", OWNER_PASSWORD)
                .withEnv("B2B_LENDING_APP_PASSWORD", APP_PASSWORD)
                .withEnv("B2B_KNOWLEDGE_PASSWORD", UUID.randomUUID().toString())
                .withEnv("KEYCLOAK_DB_PASSWORD", UUID.randomUUID().toString());
        container.start();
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
        var body = json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json);
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).method(method, body);
        if (json != null) {
            request.header("Content-Type", "application/json");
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
