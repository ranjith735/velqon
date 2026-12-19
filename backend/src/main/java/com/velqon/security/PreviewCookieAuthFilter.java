package com.velqon.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Authenticates iframe/browser requests to {@code /api/projects/{id}/preview/app/**}
 * using the HttpOnly, path-scoped {@code velqon_preview} cookie without exposing JWTs in URLs.
 */
@Component
public class PreviewCookieAuthFilter extends OncePerRequestFilter {

    private static final Pattern PREVIEW_PATH = Pattern.compile("^/api/projects/([^/]+)/preview/app(?:/.*)?$");

    private final PreviewGrantService previewGrantService;

    public PreviewCookieAuthFilter(PreviewGrantService previewGrantService) {
        this.previewGrantService = previewGrantService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            Matcher m = PREVIEW_PATH.matcher(request.getRequestURI());
            if (m.matches() && request.getCookies() != null) {
                String projectId = m.group(1);
                for (Cookie c : request.getCookies()) {
                    if ("velqon_preview".equals(c.getName())) {
                        previewGrantService.validateGrant(c.getValue(), projectId).ifPresent(grant -> {
                            var auth = new UsernamePasswordAuthenticationToken(
                                    grant.username(),
                                    null,
                                    List.of(new SimpleGrantedAuthority("ROLE_USER"))
                            );
                            SecurityContextHolder.getContext().setAuthentication(auth);
                        });
                        break;
                    }
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
