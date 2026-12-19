package com.velqon.security;

import com.velqon.config.VelqonProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final VelqonProperties properties;
    private final Map<String, WindowCounter> counters = new ConcurrentHashMap<>();

    public RateLimitFilter(VelqonProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!properties.getRateLimit().isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String method = request.getMethod();
        LimitPolicy policy = resolvePolicy(path, method, request);
        if (policy != null && !tryConsume(policy.key(), policy.maxRequests(), policy.windowSeconds())) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(policy.windowSeconds()));
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Rate limit exceeded. Try again later.\"}");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private LimitPolicy resolvePolicy(String path, String method, HttpServletRequest request) {
        if ("POST".equalsIgnoreCase(method) && ("/api/auth/login".equals(path) || "/api/auth/register".equals(path))) {
            String ip = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
            return new LimitPolicy(
                    "auth:" + ip,
                    properties.getRateLimit().getAuthMaxRequests(),
                    properties.getRateLimit().getAuthWindowSeconds()
            );
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String principal = (auth != null && auth.isAuthenticated()) ? auth.getName() : request.getRemoteAddr();
        if (principal == null) {
            principal = "anonymous";
        }

        if (path != null && path.startsWith("/api/evaluate")) {
            return new LimitPolicy(
                    "eval:" + principal,
                    properties.getRateLimit().getEvaluateMaxRequests(),
                    properties.getRateLimit().getEvaluateWindowSeconds()
            );
        }

        if ("POST".equalsIgnoreCase(method) && path != null && path.startsWith("/api/projects")) {
            return new LimitPolicy(
                    "pipeline:" + principal,
                    properties.getRateLimit().getPipelineMaxRequests(),
                    properties.getRateLimit().getPipelineWindowSeconds()
            );
        }

        return null;
    }

    boolean tryConsume(String key, int maxRequests, long windowSeconds) {
        if (maxRequests <= 0 || windowSeconds <= 0) {
            return true;
        }
        long nowMs = System.currentTimeMillis();
        long windowMs = windowSeconds * 1000L;

        if (counters.size() > 10_000) {
            counters.entrySet().removeIf(e -> nowMs - e.getValue().windowStartMs >= windowMs);
        }

        WindowCounter counter = counters.compute(key, (k, existing) -> {
            if (existing == null || nowMs - existing.windowStartMs >= windowMs) {
                return new WindowCounter(nowMs, 1);
            }
            existing.count++;
            return existing;
        });

        return counter.count <= maxRequests;
    }

    private record LimitPolicy(String key, int maxRequests, long windowSeconds) {}

    private static final class WindowCounter {
        final long windowStartMs;
        int count;

        WindowCounter(long windowStartMs, int count) {
            this.windowStartMs = windowStartMs;
            this.count = count;
        }
    }
}
