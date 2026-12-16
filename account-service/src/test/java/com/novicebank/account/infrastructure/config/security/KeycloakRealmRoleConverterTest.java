package com.novicebank.account.infrastructure.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KeycloakRealmRoleConverterTest {

    private final KeycloakRealmRoleConverter converter = new KeycloakRealmRoleConverter();

    @Test
    void mapsRealmRolesToSpringRoles() {
        Jwt jwt = jwtWith(Map.of("realm_access", Map.of("roles", List.of("CUSTOMER", "offline_access"))));

        assertThat(converter.convert(jwt))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_CUSTOMER", "ROLE_offline_access");
    }

    @Test
    void returnsNoAuthoritiesWhenTheClaimIsMissingOrMalformed() {
        assertThat(converter.convert(jwtWith(Map.of("scope", "openid")))).isEmpty();
        assertThat(converter.convert(jwtWith(Map.of("realm_access", "CUSTOMER")))).isEmpty();
        assertThat(converter.convert(jwtWith(Map.of("realm_access", Map.of("roles", "CUSTOMER"))))).isEmpty();
    }

    private static Jwt jwtWith(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "none").subject("alice");
        claims.forEach(builder::claim);
        return builder.build();
    }
}
