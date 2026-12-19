package com.velqon.security;

import com.velqon.config.VelqonProperties;
import com.velqon.controller.AuthController;
import com.velqon.controller.PipelineController;
import com.velqon.evaluation.EvaluationController;
import com.velqon.evaluation.EvaluationReport;
import com.velqon.evaluation.EvaluationService;
import com.velqon.llm.ModelProviderRegistry;
import com.velqon.model.UserDocument;
import com.velqon.repository.UserRepository;
import com.velqon.service.AsyncPipelineService;
import com.velqon.service.ContextStoreService;
import com.velqon.service.PipelineService;
import com.velqon.service.QuotaAndSubscriptionService;
import com.velqon.sandbox.SandboxRunner;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AuthController.class, EvaluationController.class, PipelineController.class})
@Import({SecurityConfig.class, JwtAuthFilter.class, PreviewCookieAuthFilter.class, PreviewGrantService.class, RateLimitFilter.class, JwtService.class})
@TestPropertySource(properties = {
        "velqon.security.jwt-secret=test-jwt-secret-must-be-at-least-32-bytes-long",
        "velqon.rate-limit.enabled=true",
        "velqon.rate-limit.auth-max-requests=3",
        "velqon.rate-limit.auth-window-seconds=60",
        "velqon.rate-limit.evaluate-max-requests=2",
        "velqon.rate-limit.evaluate-window-seconds=60"
})
class SecurityAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private EvaluationService evaluationService;

    @MockitoBean
    private PipelineService pipelineService;

    @MockitoBean
    private AsyncPipelineService asyncPipelineService;

    @MockitoBean
    private ModelProviderRegistry modelProviderRegistry;

    @MockitoBean
    private QuotaAndSubscriptionService quotaAndSubscriptionService;

    @MockitoBean
    private ContextStoreService contextStoreService;

    @Autowired
    private PreviewGrantService previewGrantService;

    @Test
    void queryTokenAuthenticationIsRejected_andBearerHeaderSucceeds() throws Exception {
        String studentJwt = jwtService.generateToken("u1", "alice", "STUDENT");
        when(pipelineService.listAll()).thenReturn(List.of());

        mockMvc.perform(get("/api/projects").queryParam("token", studentJwt))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/projects").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk());
    }

    @Test
    void previewAppEndpointRequiresAuthOrScopedCookie_andBlocksCrossProjectAccess() throws Exception {
        mockMvc.perform(get("/api/projects/p1/preview/app/"))
                .andExpect(status().isForbidden());

        String grantToken = previewGrantService.issueGrant("p1", "alice", 300);
        when(pipelineService.proxyPreview("p1", "GET", "/", null, null, null))
                .thenReturn(new SandboxRunner.ProxyResponse(200, "text/html", "<html>ok</html>".getBytes()));

        mockMvc.perform(get("/api/projects/p2/preview/app/")
                        .cookie(new Cookie("velqon_preview", grantToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/projects/p1/preview/app/")
                        .cookie(new Cookie("velqon_preview", grantToken)))
                .andExpect(status().isOk());

        String otherUserJwt = jwtService.generateToken("u2", "bob", "STUDENT");
        when(pipelineService.getStatus("p1")).thenThrow(new IllegalArgumentException("Project not found: p1"));
        mockMvc.perform(get("/api/projects/p1/preview/app/")
                        .header("Authorization", "Bearer " + otherUserJwt))
                .andExpect(status().isBadRequest());
    }

    @Test
    void evaluateEndpointRequiresAdminRole_andValidatesInputs() throws Exception {
        String studentJwt = jwtService.generateToken("u1", "alice", "STUDENT");
        String adminJwt = jwtService.generateToken("u-admin", "admin", "ADMIN");
        when(evaluationService.loadBenchmarks(anyInt())).thenReturn(List.of());
        when(evaluationService.runEvaluation(any(), anyInt()))
                .thenReturn(new EvaluationReport(0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of()));

        mockMvc.perform(post("/api/evaluate"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/evaluate").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/evaluate?k=0").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/evaluate?k=1").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk());
    }

    @Test
    void rateLimiting_enforces429OnAuthAndPerUserIsolationOnEvaluate() throws Exception {
        UserDocument user = new UserDocument();
        user.setId("u1");
        user.setUsername("alice");
        user.setPasswordHash(passwordEncoder.encode("secret123"));
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));

        String loginJson = "{\"username\":\"alice\",\"password\":\"wrong\"}";
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginJson)
                            .with(req -> { req.setRemoteAddr("10.0.0.55"); return req; }))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson)
                        .with(req -> { req.setRemoteAddr("10.0.0.55"); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        // Per-user isolation on /api/evaluate
        String admin1 = jwtService.generateToken("a1", "admin1", "ADMIN");
        String admin2 = jwtService.generateToken("a2", "admin2", "ADMIN");
        when(evaluationService.loadBenchmarks(anyInt())).thenReturn(List.of());
        when(evaluationService.runEvaluation(any(), anyInt()))
                .thenReturn(new EvaluationReport(0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of()));

        mockMvc.perform(post("/api/evaluate?k=1").header("Authorization", "Bearer " + admin1)).andExpect(status().isOk());
        mockMvc.perform(post("/api/evaluate?k=1").header("Authorization", "Bearer " + admin1)).andExpect(status().isOk());
        mockMvc.perform(post("/api/evaluate?k=1").header("Authorization", "Bearer " + admin1)).andExpect(status().isTooManyRequests());
        mockMvc.perform(post("/api/evaluate?k=1").header("Authorization", "Bearer " + admin2)).andExpect(status().isOk());
    }
}
