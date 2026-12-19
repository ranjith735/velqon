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
        String token = UUID.randomUUID().toString();
        grants.put(token, new PreviewGrant(projectId, username, Instant.now().plusSeconds(ttlSeconds)));
        return token;
    }

    public Optional<PreviewGrant> validateGrant(String token, String projectId) {
        if (token == null || token.isBlank() || projectId == null || projectId.isBlank()) {
            return Optional.empty();
        }
        PreviewGrant grant = grants.get(token);
        if (grant == null || !projectId.equals(grant.projectId()) || !grant.expiresAt().isAfter(Instant.now())) {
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
