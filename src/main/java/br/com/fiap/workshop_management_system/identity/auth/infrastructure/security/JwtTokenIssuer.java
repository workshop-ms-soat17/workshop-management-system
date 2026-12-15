package br.com.fiap.workshop_management_system.identity.auth.infrastructure.security;

import br.com.fiap.workshop_management_system.identity.SubjectType;
import br.com.fiap.workshop_management_system.identity.auth.application.exception.InvalidTokenException;
import br.com.fiap.workshop_management_system.identity.auth.application.port.IssuedToken;
import br.com.fiap.workshop_management_system.identity.auth.application.port.TokenClaims;
import br.com.fiap.workshop_management_system.identity.auth.application.port.TokenIssuer;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.Role;
import br.com.fiap.workshop_management_system.identity.auth.domain.model.UserAccount;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.LocatorAdapter;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.UUID;

/**
 * HS256 JWT issuance/parsing (ADR-003). The domain never sees this class — only the
 * {@link TokenIssuer} port it implements.
 *
 * <p>Parsing accepts two issuers (customer-cpf-authentication technical-spec, D4): tokens without a {@code kid}
 * header are the application's own and are verified with its secret; tokens with
 * {@code kid = workshop-customer-auth} come from the CPF authentication function, are verified with that
 * function's secret and are accepted only as {@code CUSTOMER}, so a leak of that secret cannot forge any other
 * role.
 */
@Component
public class JwtTokenIssuer implements TokenIssuer {

    static final Duration EXPIRATION = Duration.ofHours(1);
    static final String CUSTOMER_AUTH_ISSUER = "workshop-customer-auth";
    private static final int MINIMUM_SECRET_BYTES = 32;
    private static final String ROLE_CLAIM = "role";
    private static final String LINKED_DOMAIN_ID_CLAIM = "linkedDomainId";

    private final SecretKey key;
    private final SecretKey customerAuthKey;
    private final Clock clock;

    @Autowired
    public JwtTokenIssuer(
            @Value("${app.security.jwt.secret}") String secret,
            @Value("${app.security.customer-auth.jwt-secret}") String customerAuthSecret) {
        this(secret, customerAuthSecret, Clock.systemUTC());
    }

    JwtTokenIssuer(String secret, String customerAuthSecret, Clock clock) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        byte[] customerAuthSecretBytes = customerAuthSecret.getBytes(StandardCharsets.UTF_8);
        // Fail at startup rather than run with a broken issuer separation: an equal secret would let the
        // function's secret sign application tokens for any role.
        if (customerAuthSecretBytes.length < MINIMUM_SECRET_BYTES) {
            throw new IllegalStateException(
                    "app.security.customer-auth.jwt-secret must have at least " + MINIMUM_SECRET_BYTES + " bytes");
        }
        if (Arrays.equals(secretBytes, customerAuthSecretBytes)) {
            throw new IllegalStateException(
                    "app.security.customer-auth.jwt-secret must differ from app.security.jwt.secret");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
        this.customerAuthKey = Keys.hmacShaKeyFor(customerAuthSecretBytes);
        this.clock = clock;
    }

    @Override
    public IssuedToken issue(UserAccount account) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(EXPIRATION);
        String token = Jwts.builder()
                .subject(account.id().toString())
                .claim(ROLE_CLAIM, account.role().name())
                .claim(LINKED_DOMAIN_ID_CLAIM, stringOrNull(account.linkedDomainId()))
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
        return new IssuedToken(token, account.role(), expiresAt);
    }

    @Override
    public TokenClaims parse(String token) {
        try {
            Jws<Claims> jws = Jwts.parser()
                    .keyLocator(new IssuerKeyLocator())
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token);
            Claims claims = jws.getPayload();
            // jjwt does not require exp: without this check a token without it would never expire.
            if (claims.getExpiration() == null) {
                throw new UnsupportedJwtException("Missing expiration");
            }
            return CUSTOMER_AUTH_ISSUER.equals(jws.getHeader().getKeyId())
                    ? customerClaims(claims)
                    : userAccountClaims(claims);
        } catch (JwtException | IllegalArgumentException exception) {
            throw new InvalidTokenException(exception);
        }
    }

    private static TokenClaims userAccountClaims(Claims claims) {
        UUID userAccountId = UUID.fromString(required(claims.getSubject(), "sub"));
        Role role = Role.valueOf(required(claims.get(ROLE_CLAIM, String.class), ROLE_CLAIM));
        String linkedDomainIdRaw = claims.get(LINKED_DOMAIN_ID_CLAIM, String.class);
        UUID linkedDomainId = linkedDomainIdRaw == null ? null : UUID.fromString(linkedDomainIdRaw);
        return new TokenClaims(
                userAccountId, SubjectType.USER_ACCOUNT, role, linkedDomainId, claims.getExpiration().toInstant());
    }

    // A valid signature only proves which secret signed the token; the content still has to match the contract.
    private static TokenClaims customerClaims(Claims claims) {
        if (!CUSTOMER_AUTH_ISSUER.equals(claims.getIssuer())) {
            throw new UnsupportedJwtException("Unexpected issuer for the customer authentication key");
        }
        if (!Role.CUSTOMER.name().equals(claims.get(ROLE_CLAIM, String.class))) {
            throw new UnsupportedJwtException("The customer authentication issuer may only grant CUSTOMER");
        }
        UUID customerId = UUID.fromString(required(claims.getSubject(), "sub"));
        return new TokenClaims(
                customerId, SubjectType.CUSTOMER, Role.CUSTOMER, customerId, claims.getExpiration().toInstant());
    }

    // A missing claim must end as InvalidTokenException (401), never as a NullPointerException (500).
    private static String required(String value, String claimName) {
        if (value == null) {
            throw new UnsupportedJwtException("Missing claim " + claimName);
        }
        return value;
    }

    private static String stringOrNull(UUID value) {
        return value == null ? null : value.toString();
    }

    /** Picks the verification key from the {@code kid} header before the signature is checked. */
    private final class IssuerKeyLocator extends LocatorAdapter<Key> {

        @Override
        protected Key locate(JwsHeader header) {
            String keyId = header.getKeyId();
            if (keyId == null) {
                return key;
            }
            if (CUSTOMER_AUTH_ISSUER.equals(keyId)) {
                return customerAuthKey;
            }
            throw new UnsupportedJwtException("Unknown key ID");
        }
    }
}
