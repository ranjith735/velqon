package com.velqon.sandbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.config.VelqonProperties;
import com.velqon.model.GeneratedFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class SandboxRunner {

    private static final Set<String> ALLOWED_EXECUTABLES = Set.of("mvn", "npm", "gradle");
    private static final HttpClient PROXY_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final VelqonProperties properties;
    private final ObjectMapper objectMapper;
    private final Transport transport;

    @Autowired
    public SandboxRunner(VelqonProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, defaultTransport());
    }

    public SandboxRunner(VelqonProperties properties) {
        this(properties, new ObjectMapper(), defaultTransport());
    }

    SandboxRunner(VelqonProperties properties, ObjectMapper objectMapper, Transport transport) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transport = transport;
    }

    public Path writeProjectFiles(String projectId, List<GeneratedFile> files) {
        Path projectDir = resolveProjectDir(projectId);
        try {
            Files.createDirectories(projectDir);
            for (GeneratedFile file : files) {
                Path target = projectDir.resolve(file.getPath()).normalize();
                if (!target.startsWith(projectDir)) {
                    throw new IllegalArgumentException("Path escapes sandbox: " + file.getPath());
                }
                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                Files.writeString(target, file.getContent(), StandardCharsets.UTF_8);
            }
            return projectDir;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write files to sandbox: " + e.getMessage(), e);
        }
    }

    public RunResult runTests(String projectId, List<GeneratedFile> files, String command) {
        validateProjectId(projectId);
        validateFiles(files);
        List<String> tokens = parseAndValidateCommand(command);
        String validatedCommand = String.join(" ", tokens);

        String sandboxUrl = properties.getSandbox().getUrl();
        String authToken = properties.getSandbox().getAuthToken();
        if (sandboxUrl == null || sandboxUrl.isBlank()
                || authToken == null || authToken.isBlank() || authToken.startsWith("change-this")) {
            throw new IllegalStateException(
                    "Isolated sandbox is not configured (SANDBOX_URL / SANDBOX_AUTH_TOKEN missing). Local backend execution is disabled."
            );
        }

        String endpoint = sandboxUrl.replaceAll("/+$", "") + "/execute";
        int timeoutSeconds = Math.max(5, properties.getSandbox().getCommandTimeoutSeconds());

        try {
            List<Map<String, String>> payloadFiles = files.stream()
                    .map(f -> Map.of(
                            "path", f.getPath(),
                            "content", f.getContent() == null ? "" : f.getContent()
                    ))
                    .toList();

            Map<String, Object> body = Map.of(
                    "executionId", projectId,
                    "command", validatedCommand,
                    "timeoutSeconds", timeoutSeconds,
                    "files", payloadFiles
            );

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSeconds + 15L))
                    .header("Content-Type", "application/json")
                    .header("X-Sandbox-Token", authToken)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();

            RawResponse response = transport.send(request);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Isolated sandbox execution failed ("
                        + response.statusCode() + "): " + sanitize(response.body(), authToken));
            }

            JsonNode node = objectMapper.readTree(response.body());
            boolean passed = node.path("passed").asBoolean(false);
            int exitCode = node.path("exitCode").asInt(-1);
            String output = node.path("output").asText("");
            long durationMs = node.path("durationMs").asLong(0L);
            String jacocoCsv = node.path("jacocoCsv").asText("");
            return new RunResult(passed, exitCode, output, durationMs, jacocoCsv);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw e;
        } catch (IOException e) {
            throw new IllegalStateException("Isolated sandbox unavailable: " + sanitize(e.getMessage(), authToken), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for isolated sandbox", e);
        }
    }

    public void cleanupProjectDir(String projectId) {
        try {
            Path projectDir = resolveProjectDir(projectId);
            if (!Files.exists(projectDir)) {
                return;
            }
            try (var paths = Files.walk(projectDir)) {
                paths.sorted(Comparator.reverseOrder())
                        .forEach(path -> {
                            try {
                                Files.deleteIfExists(path);
                            } catch (IOException ignored) {
                            }
                        });
            }
        } catch (Exception ignored) {
        }
    }

    public Path resolveProjectDir(String projectId) {
        validateProjectId(projectId);
        Path root = Paths.get(properties.getSandbox().getRootDir()).toAbsolutePath().normalize();
        Path projectDir = root.resolve(projectId).normalize();
        if (!projectDir.startsWith(root)) {
            throw new IllegalArgumentException("Project directory escapes sandbox root");
        }
        return projectDir;
    }

    public List<String> parseAndValidateCommand(String command) {
        if (command == null || command.isBlank()) {
            return List.of("mvn", "test");
        }
        String trimmed = command.trim();
        if (trimmed.matches(".*[;&|`$<>\\n\\r].*")) {
            throw new IllegalArgumentException("Unsafe characters in command: " + command);
        }
        List<String> tokens = List.of(trimmed.split("\\s+"));
        if (tokens.isEmpty() || !ALLOWED_EXECUTABLES.contains(tokens.get(0))) {
            throw new IllegalArgumentException("Command executable not allowed: " + (tokens.isEmpty() ? "" : tokens.get(0)));
        }
        return tokens;
    }

    private void validateProjectId(String projectId) {
        if (projectId == null || !projectId.matches("[a-zA-Z0-9_-]+")) {
            throw new IllegalArgumentException("Invalid projectId for sandbox: " + projectId);
        }
    }

    private void validateFiles(List<GeneratedFile> files) {
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("No files provided for sandbox execution");
        }
        for (GeneratedFile file : files) {
            String p = file.getPath();
            if (p == null || p.isBlank() || p.startsWith("/") || p.contains("..")) {
                throw new IllegalArgumentException("Unsafe file path: " + p);
            }
        }
    }

    private String sanitize(String msg, String secret) {
        if (msg == null) return "";
        if (secret != null && !secret.isBlank()) {
            return msg.replace(secret, "[REDACTED]");
        }
        return msg;
    }

    private static Transport defaultTransport() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        return request -> {
            HttpResponse<String> res = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new RawResponse(res.statusCode(), res.body());
        };
    }

    @FunctionalInterface
    interface Transport {
        RawResponse send(HttpRequest request) throws IOException, InterruptedException;
    }

    record RawResponse(int statusCode, String body) {}

    public PreviewResult startPreview(String projectId, List<GeneratedFile> files, String command) {
        validateProjectId(projectId);
        validateFiles(files);
        String effectiveCmd = (command == null || command.isBlank()) ? "auto" : String.join(" ", parseAndValidateCommand(command));
        String sandboxUrl = requireSandboxUrl();
        String authToken = requireAuthToken();
        try {
            List<Map<String, String>> payloadFiles = files.stream()
                    .map(f -> Map.of("path", f.getPath(), "content", f.getContent() == null ? "" : f.getContent()))
                    .toList();
            Map<String, Object> body = Map.of(
                    "executionId", projectId,
                    "command", effectiveCmd,
                    "timeoutSeconds", 30,
                    "files", payloadFiles
            );
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(sandboxUrl + "/preview/start"))
                    .timeout(Duration.ofSeconds(55))
                    .header("Content-Type", "application/json")
                    .header("X-Sandbox-Token", authToken)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
            RawResponse response = transport.send(request);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Sandbox preview start failed (" + response.statusCode() + "): " + sanitize(response.body(), authToken));
            }
            return parsePreviewResult(response.body());
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Sandbox preview unavailable: " + sanitize(e.getMessage(), authToken), e);
        }
    }

    public void stopPreview(String projectId) {
        postProjectControl(projectId, "/preview/stop", "Sandbox preview stop failed: ");
    }

    public void deleteWorkspace(String projectId) {
        postProjectControl(projectId, "/workspace/delete", "Sandbox workspace delete failed: ");
    }

    private void postProjectControl(String projectId, String path, String errorPrefix) {
        validateProjectId(projectId);
        String sandboxUrl = requireSandboxUrl();
        String authToken = requireAuthToken();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(sandboxUrl + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("X-Sandbox-Token", authToken)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(Map.of("projectId", projectId))))
                    .build();
            transport.send(request);
        } catch (Exception e) {
            throw new IllegalStateException(errorPrefix + sanitize(e.getMessage(), authToken), e);
        }
    }

    public PreviewResult getPreviewStatus(String projectId) {
        validateProjectId(projectId);
        String sandboxUrl = requireSandboxUrl();
        String authToken = requireAuthToken();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(sandboxUrl + "/preview/status?projectId=" + projectId))
                    .timeout(Duration.ofSeconds(10))
                    .header("X-Sandbox-Token", authToken)
                    .GET()
                    .build();
            RawResponse response = transport.send(request);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new PreviewResult(projectId, false, false, 0, "NONE", "", "Preview status unavailable");
            }
            return parsePreviewResult(response.body());
        } catch (Exception e) {
            return new PreviewResult(projectId, false, false, 0, "NONE", "", sanitize(e.getMessage(), authToken));
        }
    }

    public ProxyResponse proxyPreview(String projectId, String method, String subPath, String query, byte[] body, String contentType) {
        validateProjectId(projectId);
        String sandboxUrl = requireSandboxUrl();
        String authToken = requireAuthToken();
        String cleanSub = (subPath == null || subPath.isBlank()) ? "/" : (subPath.startsWith("/") ? subPath : "/" + subPath);
        String target = sandboxUrl + "/preview/proxy/" + projectId + cleanSub + (query != null && !query.isBlank() ? "?" + query : "");
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(target))
                    .timeout(Duration.ofSeconds(15))
                    .header("X-Sandbox-Token", authToken);
            if (contentType != null && !contentType.isBlank()) {
                rb.header("Content-Type", contentType);
            }
            String m = method == null ? "GET" : method.toUpperCase();
            if ("POST".equals(m) || "PUT".equals(m) || "PATCH".equals(m)) {
                rb.method(m, HttpRequest.BodyPublishers.ofByteArray(body == null ? new byte[0] : body));
            } else {
                rb.method(m, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<byte[]> resp = PROXY_CLIENT.send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
            String ct = resp.headers().firstValue("Content-Type").orElse("text/html; charset=utf-8");
            return new ProxyResponse(resp.statusCode(), ct, resp.body() == null ? new byte[0] : resp.body());
        } catch (Exception e) {
            throw new IllegalStateException("Preview proxy error: " + sanitize(e.getMessage(), authToken), e);
        }
    }

    private String requireSandboxUrl() {
        String sandboxUrl = properties.getSandbox().getUrl();
        if (sandboxUrl == null || sandboxUrl.isBlank()) {
            throw new IllegalStateException("Isolated sandbox is not configured (SANDBOX_URL missing).");
        }
        return sandboxUrl.replaceAll("/+$", "");
    }

    private String requireAuthToken() {
        String authToken = properties.getSandbox().getAuthToken();
        if (authToken == null || authToken.isBlank() || authToken.startsWith("change-this")) {
            throw new IllegalStateException("Isolated sandbox is not configured (SANDBOX_AUTH_TOKEN missing).");
        }
        return authToken;
    }

    private PreviewResult parsePreviewResult(String json) throws IOException {
        JsonNode node = objectMapper.readTree(json);
        return new PreviewResult(
                node.path("projectId").asText(""),
                node.path("running").asBoolean(false),
                node.path("healthy").asBoolean(false),
                node.path("port").asInt(0),
                node.path("mode").asText("NONE"),
                node.path("logs").asText(""),
                node.path("error").asText("")
        );
    }

    public record PreviewResult(String projectId, boolean running, boolean healthy, int port, String mode, String logs, String error) {}
    public record ProxyResponse(int statusCode, String contentType, byte[] body) {}

    public record RunResult(boolean passed, int exitCode, String output, long durationMs, String jacocoCsv) {
        public RunResult(boolean passed, int exitCode, String output, long durationMs) {
            this(passed, exitCode, output, durationMs, "");
        }
    }
}
