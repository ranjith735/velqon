package com.velqon.controller;

import com.velqon.config.VelqonProperties;
import com.velqon.llm.ModelProviderRegistry;
import com.velqon.model.GeneratedFile;
import com.velqon.model.Project;
import com.velqon.model.PromptLogDocument;
import com.velqon.sandbox.SandboxRunner;
import com.velqon.security.PreviewGrantService;
import com.velqon.service.AsyncPipelineService;
import com.velqon.service.PipelineService;
import com.velqon.service.QuotaAndSubscriptionService;
import com.velqon.service.QuotaExceededException;
import com.velqon.service.TokenBudgetExceededException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/projects")
public class PipelineController {

    private final PipelineService pipelineService;
    private final AsyncPipelineService asyncPipelineService;
    private final VelqonProperties properties;
    private final ModelProviderRegistry providerRegistry;
    private final QuotaAndSubscriptionService quotaService;
    private final PreviewGrantService previewGrantService;

    @Autowired
    public PipelineController(
            PipelineService pipelineService,
            AsyncPipelineService asyncPipelineService,
            VelqonProperties properties,
            ModelProviderRegistry providerRegistry,
            QuotaAndSubscriptionService quotaService,
            PreviewGrantService previewGrantService
    ) {
        this.pipelineService = pipelineService;
        this.asyncPipelineService = asyncPipelineService;
        this.properties = properties;
        this.providerRegistry = providerRegistry;
        this.quotaService = quotaService;
        this.previewGrantService = previewGrantService;
    }

    @GetMapping("/models")
    public Map<String, Object> modelConfig() {
        String provider = properties.getLlm().getProvider();
        String activeModel = "gemini".equalsIgnoreCase(provider)
                ? properties.getGemini().getModel()
                : properties.getAnthropic().getModel();
        return Map.of(
                "provider", provider,
                "activeModel", activeModel,
                "demoMode", properties.getAnthropic().isDemoMode(),
                "maxDebugRetries", properties.getPipeline().getMaxDebugRetries(),
                "geminiConfigured", properties.getGemini().getApiKey() != null && !properties.getGemini().getApiKey().isBlank() && !properties.getGemini().getApiKey().startsWith("your-"),
                "anthropicConfigured", properties.getAnthropic().getApiKey() != null && !properties.getAnthropic().getApiKey().isBlank() && !properties.getAnthropic().getApiKey().startsWith("your-"),
                "providers", providerRegistry.listProviders()
        );
    }

    @GetMapping
    public List<Project> list() {
        return pipelineService.listAll();
    }

    @PostMapping
    public Project create(@RequestBody CreateRequest request) {
        return pipelineService.create(request.name(), request.requirement(), request.provider(), request.model());
    }

    @PostMapping("/{id}/analyze")
    public Project analyze(@PathVariable String id, Authentication auth) {
        quotaService.consumeExecutionCredit(auth.getName(), id, "ANALYZE");
        return pipelineService.analyze(id);
    }

    @PostMapping("/{id}/generate")
    public Project generate(@PathVariable String id, Authentication auth) {
        quotaService.consumeExecutionCredit(auth.getName(), id, "GENERATE");
        return pipelineService.generate(id);
    }

    @PostMapping("/{id}/chat")
    public Project chat(
            @PathVariable String id,
            @RequestBody ChatRequest request,
            Authentication auth
    ) {
        if (request.provider() != null && !request.provider().isBlank()
                && !request.provider().equalsIgnoreCase(properties.getLlm().getProvider())) {
            boolean ok = providerRegistry.listProviders().stream()
                    .anyMatch(p -> p.id().equalsIgnoreCase(request.provider()) && p.configured());
            if (!ok) {
                throw new IllegalArgumentException("Requested provider is not configured: " + request.provider());
            }
        }
        quotaService.consumeExecutionCredit(auth.getName(), id, "CHAT");
        return pipelineService.chat(id, request.message(), request.attachedFiles());
    }

    @PostMapping("/{id}/tests")
    public Project tests(@PathVariable String id) {
        return pipelineService.runTests(id);
    }

    @PostMapping("/{id}/debug")
    public Project debug(@PathVariable String id) {
        return pipelineService.debug(id);
    }

    @PostMapping("/{id}/docs")
    public Project docs(@PathVariable String id) {
        return pipelineService.generateDocs(id);
    }

    @PostMapping("/{id}/review")
    public Project review(@PathVariable String id) {
        return pipelineService.review(id);
    }

    @PostMapping("/{id}/security-scan")
    public Project securityScan(@PathVariable String id) {
        return pipelineService.securityScan(id);
    }

    @PostMapping("/{id}/deploy")
    public Project deploy(@PathVariable String id, @RequestBody(required = false) DeployRequest request) {
        boolean approved = request != null && request.approved();
        return pipelineService.deploy(id, approved);
    }

    @GetMapping("/{id}/status")
    public Project status(@PathVariable String id) {
        return pipelineService.getStatus(id);
    }

    @GetMapping("/{id}/logs")
    public List<PromptLogDocument> logs(@PathVariable String id) {
        return pipelineService.getPromptLogs(id);
    }

    @PostMapping("/{id}/run-async")
    public ResponseEntity<AsyncPipelineService.JobStatus> runAsync(@PathVariable String id, Authentication auth) {
        pipelineService.getStatus(id);
        asyncPipelineService.assertNoActiveJob(id);
        pipelineService.assertTokenBudgetAvailable(id, 1);
        quotaService.consumeExecutionCredit(auth.getName(), id, "RUN_ASYNC");
        return ResponseEntity.accepted().body(asyncPipelineService.enqueueFullPipeline(id));
    }

    @PostMapping("/{id}/run-multi")
    public ResponseEntity<AsyncPipelineService.JobStatus> runMulti(@PathVariable String id, Authentication auth) {
        pipelineService.getStatus(id);
        asyncPipelineService.assertNoActiveJob(id);
        pipelineService.assertTokenBudgetAvailable(id, 3);
        quotaService.consumeExecutionCredit(auth.getName(), id, "RUN_MULTI");
        return ResponseEntity.accepted().body(asyncPipelineService.enqueueMultiSolution(id));
    }

    @PostMapping("/{id}/solutions/{solutionId}/retry")
    public ResponseEntity<AsyncPipelineService.JobStatus> retrySolution(
            @PathVariable String id,
            @PathVariable String solutionId,
            Authentication auth
    ) {
        pipelineService.getStatus(id);
        asyncPipelineService.assertNoActiveJob(id);
        pipelineService.assertTokenBudgetAvailable(id, 1);
        if (pipelineService.getSolutionRetryCount(id, solutionId) >= 1) {
            quotaService.consumeExecutionCredit(auth.getName(), id, "RETRY_SOLUTION:" + solutionId);
        }
        return ResponseEntity.accepted().body(asyncPipelineService.enqueueRetrySolution(id, solutionId));
    }

    @PostMapping("/{id}/solutions/{solutionId}/select")
    public Project selectSolution(@PathVariable String id, @PathVariable String solutionId) {
        return pipelineService.selectSolution(id, solutionId);
    }

    @GetMapping("/{id}/solutions/{solutionId}/download")
    public ResponseEntity<byte[]> downloadSolution(@PathVariable String id, @PathVariable String solutionId) {
        byte[] zipBytes = pipelineService.downloadSolutionZip(id, solutionId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"velqon-" + id + "-" + solutionId + ".zip\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(zipBytes);
    }

    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable String id) {
        pipelineService.getStatus(id);
        return asyncPipelineService.subscribe(id);
    }

    @GetMapping("/jobs/{jobId}")
    public AsyncPipelineService.JobStatus jobStatus(@PathVariable String jobId) {
        return asyncPipelineService.getJobStatus(jobId);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable String id) {
        byte[] zipBytes = pipelineService.downloadZip(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"velqon-" + id + ".zip\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(zipBytes);
    }

    @PostMapping("/{id}/preview/start")
    public ResponseEntity<SandboxRunner.PreviewResult> startPreview(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth,
            HttpServletResponse response
    ) {
        String cmd = body != null ? body.get("command") : null;
        SandboxRunner.PreviewResult res = pipelineService.startPreview(id, cmd);
        if (auth != null && auth.isAuthenticated()) {
            attachPreviewCookie(response, id, auth.getName());
        }
        return ResponseEntity.ok(res);
    }

    @PostMapping("/{id}/preview/restart")
    public ResponseEntity<SandboxRunner.PreviewResult> restartPreview(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth,
            HttpServletResponse response
    ) {
        pipelineService.stopPreview(id);
        return startPreview(id, body, auth, response);
    }

    @PostMapping("/{id}/preview/stop")
    public ResponseEntity<Map<String, Object>> stopPreview(@PathVariable String id, HttpServletResponse response) {
        pipelineService.stopPreview(id);
        previewGrantService.revokeForProject(id);
        ResponseCookie clear = ResponseCookie.from("velqon_preview", "")
                .httpOnly(true)
                .sameSite("Lax")
                .path("/api/projects/" + id + "/preview/app")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, clear.toString());
        return ResponseEntity.ok(Map.of("projectId", id, "stopped", true));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> deleteProject(@PathVariable String id, HttpServletResponse response) {
        pipelineService.deleteProject(id);
        previewGrantService.revokeForProject(id);
        ResponseCookie clear = ResponseCookie.from("velqon_preview", "")
                .httpOnly(true)
                .sameSite("Lax")
                .path("/api/projects/" + id + "/preview/app")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, clear.toString());
        return ResponseEntity.ok(Map.of("projectId", id, "deleted", true));
    }

    @GetMapping("/{id}/preview/status")
    public SandboxRunner.PreviewResult previewStatus(
            @PathVariable String id,
            Authentication auth,
            HttpServletResponse response
    ) {
        SandboxRunner.PreviewResult res = pipelineService.getPreviewStatus(id);
        if (res != null && res.running() && auth != null && auth.isAuthenticated()) {
            attachPreviewCookie(response, id, auth.getName());
        }
        return res;
    }

    private void attachPreviewCookie(HttpServletResponse response, String projectId, String username) {
        String grantToken = previewGrantService.issueGrant(projectId, username, 7200);
        ResponseCookie cookie = ResponseCookie.from("velqon_preview", grantToken)
                .httpOnly(true)
                .sameSite("Lax")
                .path("/api/projects/" + projectId + "/preview/app")
                .maxAge(7200)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    @RequestMapping(value = {"/{id}/preview/app", "/{id}/preview/app/**"})
    public ResponseEntity<byte[]> proxyPreviewApp(
            @PathVariable String id,
            @RequestBody(required = false) byte[] body,
            Authentication auth,
            HttpServletRequest request
    ) {
        boolean authorized = false;
        if (auth != null && auth.isAuthenticated()) {
            pipelineService.getStatus(id);
            authorized = true;
        } else if (request.getCookies() != null) {
            for (Cookie c : request.getCookies()) {
                if ("velqon_preview".equals(c.getName())
                        && previewGrantService.validateGrant(c.getValue(), id).isPresent()) {
                    authorized = true;
                    break;
                }
            }
        }
        if (!authorized) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"error\":\"Preview authorization required\"}".getBytes());
        }
        String prefix = "/api/projects/" + id + "/preview/app";
        String uri = request.getRequestURI();
        String subPath = uri.length() > prefix.length() ? uri.substring(prefix.length()) : "/";
        if (subPath.isEmpty()) subPath = "/";
        SandboxRunner.ProxyResponse proxied = pipelineService.proxyPreview(
                id, request.getMethod(), subPath, request.getQueryString(), body, request.getContentType());
        return ResponseEntity.status(proxied.statusCode())
                .header(HttpHeaders.CONTENT_TYPE, proxied.contentType())
                .body(proxied.body());
    }

    @ExceptionHandler(QuotaExceededException.class)
    public ResponseEntity<Map<String, Object>> handleQuotaExceeded(QuotaExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).body(Map.of(
                "error", ex.getMessage(),
                "code", "DAILY_QUOTA_EXCEEDED",
                "dailyUsed", ex.getDailyUsed(),
                "dailyLimit", ex.getDailyLimit(),
                "planTier", ex.getPlanTier(),
                "nextResetAt", ex.getNextResetAt(),
                "resetDisplay", ex.getResetDisplay()
        ));
    }

    @ExceptionHandler(TokenBudgetExceededException.class)
    public ResponseEntity<Map<String, Object>> handleTokenBudgetExceeded(TokenBudgetExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).body(Map.of(
                "error", ex.getMessage(),
                "code", "DAILY_TOKEN_BUDGET_EXCEEDED",
                "dailyTokensUsed", ex.getDailyTokensUsed(),
                "dailyTokensReserved", ex.getDailyTokensReserved(),
                "dailyTokenLimit", ex.getDailyTokenLimit(),
                "nextResetAt", ex.getNextResetAt(),
                "resetDisplay", ex.getResetDisplay()
        ));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> handleBadRequest(RuntimeException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    public record CreateRequest(String name, String requirement, String provider, String model) {}
    public record DeployRequest(boolean approved) {}
    public record ChatRequest(String message, List<GeneratedFile> attachedFiles, String provider, String model) {}
}
