package com.novicebank.gateway.support;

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

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class TestTokens {

    public static final String ISSUER = "https://issuer.novicebank.test/realms/novicebank";
    public static final String AUDIENCE = "novicebank-api";

    private static final TestTokens INSTANCE = new TestTokens();

    private final RSAKey signingKey = generateKey();
    private final RSAKey unknownKey = generateKey();
    private final HttpServer jwksServer;

    private TestTokens() {
        try {
            jwksServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] jwks = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        jwksServer.createContext("/certs", exchange -> {
            try (exchange; OutputStream output = exchange.getResponseBody()) {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jwks.length);
                output.write(jwks);
            }
        });
        jwksServer.start();
    }

    public static TestTokens instance() {
        return INSTANCE;
    }

    public String jwkSetUri() {
        return "http://" + jwksServer.getAddress().getHostString() + ":" + jwksServer.getAddress().getPort()
                + "/certs";
    }

    public String customer() {
        return sign(signingKey, claims(AUDIENCE, Instant.now().plus(Duration.ofMinutes(5))));
    }

    public String forAudience(String audience) {
        return sign(signingKey, claims(audience, Instant.now().plus(Duration.ofMinutes(5))));
    }

    public String expired() {
        return sign(signingKey, claims(AUDIENCE, Instant.now().minus(Duration.ofMinutes(5))));
    }

    public String signedByUnknownKey() {
        return sign(unknownKey, claims(AUDIENCE, Instant.now().plus(Duration.ofMinutes(5))));
    }

    private static JWTClaimsSet claims(String audience, Instant expiresAt) {
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject("customer-" + UUID.randomUUID())
                .audience(audience)
                .issueTime(Date.from(expiresAt.minus(Duration.ofMinutes(10))))
                .expirationTime(Date.from(expiresAt))
                .claim("realm_access", Map.of("roles", List.of("CUSTOMER")))
                .build();
    }

    private static String sign(RSAKey key, JWTClaimsSet claims) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                    claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
