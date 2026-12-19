package com.velqon.security;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class PreviewGrantService {

    private final ConcurrentHashMap<String, PreviewGrant> grants = new ConcurrentHashMap<>();

    public String issueGrant(String projectId, String username, long ttlSeconds) {
        Instant now = Instant.now();
        if (grants.size() > 1000) {
            grants.entrySet().removeIf(e -> !e.getValue().expiresAt().isAfter(now));
        }
        String token = UUID.randomUUID().toString();
        grants.put(token, new PreviewGrant(projectId, username, now.plusSeconds(ttlSeconds)));
        return token;
    }

    public Optional<PreviewGrant> validateGrant(String token, String projectId) {
        if (token == null || token.isBlank() || projectId == null || projectId.isBlank()) {
            return Optional.empty();
        }
        PreviewGrant grant = grants.get(token);
        if (grant == null) {
            return Optional.empty();
        }
        if (!grant.expiresAt().isAfter(Instant.now())) {
            grants.remove(token, grant);
            return Optional.empty();
        }
        if (!projectId.equals(grant.projectId())) {
            return Optional.empty();
        }
        return Optional.of(grant);
    }

    public void revokeForProject(String projectId) {
        if (projectId != null) {
            grants.entrySet().removeIf(e -> projectId.equals(e.getValue().projectId()));
        }
    }

    public record PreviewGrant(String projectId, String username, Instant expiresAt) {}
}
