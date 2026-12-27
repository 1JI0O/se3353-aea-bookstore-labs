package org.sjtu.se.bookstore.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.sjtu.se.bookstore.entity.User;

import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.*;

class JwtServiceTest {
    static final String SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    private final JwtService service = new JwtService(SECRET, "test-issuer", 3600);

    @Test
    void generatedTokenCarriesVerifiedIdentity() {
        User user = new User();
        user.setId(7L); user.setUsername("reader"); user.setRole("CUSTOMER");
        assertThat(service.verify(service.issue(user))).isEqualTo(new JwtPrincipal(7, "reader", "CUSTOMER"));
    }

    @Test
    void rejectsTamperedSignatureAndWrongSigningKey() {
        String token = signed(SECRET, "test-issuer", Instant.now().plusSeconds(60), true);
        String[] parts = token.split("\\.");
        parts[2] = (parts[2].startsWith("A") ? "B" : "A") + parts[2].substring(1);
        assertThatThrownBy(() -> service.verify(String.join(".", parts))).isInstanceOf(JwtException.class);
        String other = "YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODk=";
        assertThatThrownBy(() -> service.verify(signed(other, "test-issuer", Instant.now().plusSeconds(60), true)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredWrongIssuerMissingExpiryAndMalformedTokens() {
        assertThatThrownBy(() -> service.verify(signed(SECRET, "test-issuer", Instant.now().minusSeconds(60), true)))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> service.verify(signed(SECRET, "other-issuer", Instant.now().plusSeconds(60), true)))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> service.verify(signed(SECRET, "test-issuer", Instant.now().plusSeconds(60), false)))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> service.verify("not-a-jwt")).isInstanceOf(JwtException.class);
    }

    @Test
    void refusesWeakSecretAndInvalidLifetime() {
        assertThatThrownBy(() -> new JwtService("YWJj", "test", 3600)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtService(SECRET, "test", 0)).isInstanceOf(IllegalArgumentException.class);
    }

    static String signed(String secret, String issuer, Instant expiry, boolean includeExpiry) {
        var builder = Jwts.builder().issuer(issuer).subject("7")
                .claim("username", "reader").claim("role", "CUSTOMER")
                .issuedAt(Date.from(Instant.now().minusSeconds(120)));
        if (includeExpiry) builder.expiration(Date.from(expiry));
        return builder.signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret)), Jwts.SIG.HS256).compact();
    }
}
