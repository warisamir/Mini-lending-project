package com.waris.lending.platform.test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

/** A minimal login server: publishes a signing key and issues tokens, so tests use the real token checks. */
public class TestIdentityProvider {

    private static final String KEY_ID = "test-key";
    /** The tokens fit every service, like those of the real web client. */
    private static final List<String> SERVICES = List.of("loan-service", "payment-service");

    private final RSAKey key = newKey();
    private final String issuer;

    TestIdentityProvider() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            issuer = "http://localhost:" + server.getAddress().getPort();
            serve(server, "/.well-known/openid-configuration", """
                    {"issuer": "%s", "jwks_uri": "%s/jwks", "subject_types_supported": ["public"]}
                    """.formatted(issuer, issuer));
            serve(server, "/jwks", new JWKSet(key.toPublicJWK()).toString());
            server.start();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public String issuer() {
        return issuer;
    }

    public String token(String subject, String... roles) {
        return sign(key, issuer, SERVICES, subject, Duration.ofMinutes(5), roles);
    }

    public String tokenForOtherService(String subject, String... roles) {
        return sign(key, issuer, List.of("another-service"), subject, Duration.ofMinutes(5), roles);
    }

    public String expiredToken(String subject, String... roles) {
        return sign(key, issuer, SERVICES, subject, Duration.ofMinutes(-5), roles);
    }

    public String tokenFromOtherIssuer(String subject, String... roles) {
        return sign(key, "http://localhost:1", SERVICES, subject, Duration.ofMinutes(5), roles);
    }

    /** Same claims and key id as a real token, but signed with a different key. */
    public String forgedToken(String subject, String... roles) {
        return sign(newKey(), issuer, SERVICES, subject, Duration.ofMinutes(5), roles);
    }

    private static String sign(RSAKey key, String issuer, List<String> audience, String subject, Duration validFor,
            String... roles) {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject(subject)
                .issueTime(Date.from(now.minusSeconds(600))).expirationTime(Date.from(now.plus(validFor)))
                .claim("realm_access", Map.of("roles", List.of(roles))).build();
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
        try {
            token.sign(new RSASSASigner(key));
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
        return token.serialize();
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(KEY_ID).generate();
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void serve(HttpServer server, String path, String json) {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        server.createContext(path, exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
    }

}
