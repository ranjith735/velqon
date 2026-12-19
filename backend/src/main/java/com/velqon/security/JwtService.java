package com.velqon.security;

import com.velqon.config.VelqonProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

    private final VelqonProperties properties;

    public JwtService(VelqonProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void validateSecret() {
        String secret = properties.getSecurity().getJwtSecret();
        if (secret == null || secret.isBlank()
                || secret.startsWith("change-this")
                || secret.startsWith("your-")
                || secret.startsWith("velqon-dev")
                || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET must be configured via environment with at least 32 bytes (256 bits) and must not use a placeholder."
            );
        }
    }

    public String generateToken(String userId, String username) {
        return generateToken(userId, username, "STUDENT");
    }

    public String generateToken(String userId, String username, String role) {
        String normalizedRole = (role == null || role.isBlank()) ? "STUDENT" : role.trim().toUpperCase(java.util.Locale.ROOT);
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(properties.getSecurity().getJwtExpirationSeconds());
        return Jwts.builder()
                .subject(username)
                .claim("uid", userId)
                .claim("role", normalizedRole)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(signingKey())
                .compact();
    }

    public String extractUsername(String token) {
        return parseClaims(token).getSubject();
    }

    public String extractRole(String token) {
        String role = parseClaims(token).get("role", String.class);
        return (role == null || role.isBlank()) ? "STUDENT" : role.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public boolean isValid(String token) {
        try {
            Claims claims = parseClaims(token);
            return claims.getExpiration().after(new Date());
        } catch (Exception e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(signingKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private SecretKey signingKey() {
        byte[] keyBytes = properties.getSecurity().getJwtSecret().getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
