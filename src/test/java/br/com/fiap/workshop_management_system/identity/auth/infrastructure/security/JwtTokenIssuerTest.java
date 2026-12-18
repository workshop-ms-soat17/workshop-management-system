package br.com.fiap.workshop_management_system.identity.auth.infrastructure.security;

import br.com.fiap.workshop_management_system.identity.SubjectType;
import br.com.fiap.workshop_management_system.identity.auth.application.exception.InvalidTokenException;
import br.com.fiap.workshop_management_system.identity.auth.application.port.IssuedToken;
import br.com.fiap.workshop_management_system.identity.auth.application.port.TokenClaims;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Role;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.UserAccount;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Username;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtTokenIssuerTest {

    private static final String SECRET = "unit-test-secret-with-at-least-32-bytes-of-length";
    private static final String CUSTOMER_AUTH_SECRET = "unit-test-customer-auth-secret-with-32-bytes-or-more";
    private static final Instant NOW = Instant.parse("2026-08-24T12:00:00Z");
    private static final Duration CUSTOMER_TOKEN_TTL = Duration.ofMinutes(15);

    private final JwtTokenIssuer issuer =
            new JwtTokenIssuer(SECRET, CUSTOMER_AUTH_SECRET, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void roundTripsIssueAndParseForAnAccountLinkedToADomainAggregate() {
        UUID linkedDomainId = UUID.randomUUID();
        UserAccount account = UserAccount.create(
                new Username("john.tech"), "$2a$10$hashvalue", Role.TECHNICIAN, linkedDomainId, NOW);

        IssuedToken issuedToken = issuer.issue(account);
        TokenClaims claims = issuer.parse(issuedToken.token());

        assertEquals(account.id(), claims.subjectId());
        assertEquals(SubjectType.USER_ACCOUNT, claims.subjectType());
        assertEquals(Role.TECHNICIAN, claims.role());
        assertEquals(linkedDomainId, claims.linkedDomainId());
        assertEquals(NOW.plus(JwtTokenIssuer.EXPIRATION), claims.expiresAt());
        assertEquals(NOW.plus(JwtTokenIssuer.EXPIRATION), issuedToken.expiresAt());
    }

    @Test
    void roundTripsIssueAndParseForAnAccountWithoutALinkedDomainId() {
        UserAccount account = UserAccount.create(new Username("admin"), "$2a$10$hashvalue", Role.ADMIN, null, NOW);

        TokenClaims claims = issuer.parse(issuer.issue(account).token());

        assertNull(claims.linkedDomainId());
    }

    @Test
    void rejectsAnExpiredToken() {
        UserAccount account = UserAccount.create(new Username("admin"), "$2a$10$hashvalue", Role.ADMIN, null, NOW);
        String token = issuer.issue(account).token();

        Clock later = Clock.fixed(NOW.plus(JwtTokenIssuer.EXPIRATION).plusSeconds(1), ZoneOffset.UTC);
        JwtTokenIssuer laterIssuer = new JwtTokenIssuer(SECRET, CUSTOMER_AUTH_SECRET, later);

        assertThrows(InvalidTokenException.class, () -> laterIssuer.parse(token));
    }

    @Test
    void rejectsATokenSignedWithADifferentSecret() {
        UserAccount account = UserAccount.create(new Username("admin"), "$2a$10$hashvalue", Role.ADMIN, null, NOW);
        String token = issuer.issue(account).token();
        JwtTokenIssuer otherIssuer = new JwtTokenIssuer(
                "a-completely-different-secret-with-at-least-32-bytes", CUSTOMER_AUTH_SECRET,
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThrows(InvalidTokenException.class, () -> otherIssuer.parse(token));
    }

    @Test
    void rejectsAMalformedToken() {
        assertThrows(InvalidTokenException.class, () -> issuer.parse("not-a-jwt"));
    }

    @Test
    void rejectsAnApplicationTokenWithoutExpiration() {
        String token = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "ADMIN")
                .signWith(applicationKey())
                .compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    @Test
    void rejectsAnApplicationTokenWithoutRole() {
        String token = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .expiration(Date.from(NOW.plusSeconds(60)))
                .signWith(applicationKey())
                .compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    // --- tokens from the CPF authentication function (customer-cpf-authentication technical-spec, D4/D5) ---

    @Test
    void acceptsACustomerTokenFromTheCpfAuthenticationFunction() {
        UUID customerId = UUID.randomUUID();

        TokenClaims claims = issuer.parse(customerToken().subject(customerId.toString()).compact());

        assertEquals(customerId, claims.subjectId());
        assertEquals(SubjectType.CUSTOMER, claims.subjectType());
        assertEquals(Role.CUSTOMER, claims.role());
        assertEquals(customerId, claims.linkedDomainId());
        assertEquals(NOW.plus(CUSTOMER_TOKEN_TTL), claims.expiresAt());
    }

    @Test
    void rejectsAnExpiredCustomerToken() {
        String token = customerToken().compact();
        Clock later = Clock.fixed(NOW.plus(CUSTOMER_TOKEN_TTL).plusSeconds(1), ZoneOffset.UTC);
        JwtTokenIssuer laterIssuer = new JwtTokenIssuer(SECRET, CUSTOMER_AUTH_SECRET, later);

        assertThrows(InvalidTokenException.class, () -> laterIssuer.parse(token));
    }

    @Test
    void rejectsACustomerAuthenticationTokenClaimingAnotherRole() {
        String token = customerToken().claim("role", "ADMIN").compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    @Test
    void rejectsACustomerAuthenticationTokenWithAnotherIssuer() {
        String token = customerToken().issuer("someone-else").compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    @Test
    void rejectsACustomerAuthenticationTokenWithoutExpiration() {
        String token = customerToken().expiration(null).compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    @Test
    void rejectsATokenWithTheCustomerKeyIdSignedWithTheApplicationSecret() {
        String token = customerToken().signWith(applicationKey()).compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    @Test
    void rejectsATokenWithoutKeyIdSignedWithTheCustomerSecret() {
        // Without kid the application key is used, so the function's secret cannot sign application tokens.
        String token = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "ADMIN")
                .expiration(Date.from(NOW.plusSeconds(60)))
                .signWith(customerAuthKey())
                .compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    @Test
    void rejectsATokenWithAnUnknownKeyId() {
        String token = customerToken().header().keyId("unknown-issuer").and().compact();

        assertThrows(InvalidTokenException.class, () -> issuer.parse(token));
    }

    // --- startup validation of the configured secrets ---

    @Test
    void refusesACustomerAuthenticationSecretShorterThan32Bytes() {
        assertThrows(IllegalStateException.class,
                () -> new JwtTokenIssuer(SECRET, "too-short", Clock.fixed(NOW, ZoneOffset.UTC)));
    }

    @Test
    void refusesACustomerAuthenticationSecretEqualToTheApplicationSecret() {
        assertThrows(IllegalStateException.class,
                () -> new JwtTokenIssuer(SECRET, SECRET, Clock.fixed(NOW, ZoneOffset.UTC)));
    }

    /** Builds a token exactly as the contract table of the technical-spec describes the function's output. */
    private static JwtBuilder customerToken() {
        return Jwts.builder()
                .header().keyId(JwtTokenIssuer.CUSTOMER_AUTH_ISSUER).and()
                .issuer(JwtTokenIssuer.CUSTOMER_AUTH_ISSUER)
                .subject(UUID.randomUUID().toString())
                .claim("role", "CUSTOMER")
                .issuedAt(Date.from(NOW))
                .expiration(Date.from(NOW.plus(CUSTOMER_TOKEN_TTL)))
                .signWith(customerAuthKey());
    }

    private static SecretKey applicationKey() {
        return Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    }

    private static SecretKey customerAuthKey() {
        return Keys.hmacShaKeyFor(CUSTOMER_AUTH_SECRET.getBytes(StandardCharsets.UTF_8));
    }
}
