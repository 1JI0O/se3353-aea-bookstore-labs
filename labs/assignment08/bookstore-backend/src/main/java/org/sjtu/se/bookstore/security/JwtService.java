package org.sjtu.se.bookstore.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.sjtu.se.bookstore.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {
    private final SecretKey key;
    private final String issuer;
    private final long ttlSeconds;

    public JwtService(@Value("${security.jwt.secret}") String secret,
                      @Value("${security.jwt.issuer}") String issuer,
                      @Value("${security.jwt.ttl-seconds}") long ttlSeconds) {
        byte[] decoded = Decoders.BASE64.decode(secret);
        if (decoded.length < 32 || ttlSeconds <= 0) {
            throw new IllegalArgumentException("JWT_SECRET 必须为至少 32 字节的 Base64 密钥，TTL 必须大于 0");
        }
        this.key = Keys.hmacShaKeyFor(decoded);
        this.issuer = issuer;
        this.ttlSeconds = ttlSeconds;
    }

    public String issue(User user) {
        Instant now = Instant.now();
        return Jwts.builder().issuer(issuer).subject(user.getId().toString())
                .claim("username", user.getUsername()).claim("role", user.getRole())
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key, Jwts.SIG.HS256).compact();
    }

    public JwtPrincipal verify(String token) {
        Claims claims = Jwts.parser().verifyWith(key).requireIssuer(issuer)
                .build().parseSignedClaims(token).getPayload();
        try {
            long id = Long.parseLong(claims.getSubject());
            String username = claims.get("username", String.class);
            String role = claims.get("role", String.class);
            if (id <= 0 || username == null || username.isBlank()
                    || !("ADMIN".equals(role) || "CUSTOMER".equals(role))
                    || claims.getExpiration() == null || claims.getIssuedAt() == null
                    || claims.getIssuedAt().after(new Date())) {
                throw new JwtException("Invalid identity claims");
            }
            return new JwtPrincipal(id, username, role);
        } catch (IllegalArgumentException exception) {
            throw new JwtException("Invalid subject", exception);
        }
    }

    public long ttlSeconds() { return ttlSeconds; }
}
