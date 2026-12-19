import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class SandboxServer {

    private static final int MAX_OUTPUT_CHARS = 32_768;
    private static final int MAX_FILES = 100;
    private static final int MAX_TOTAL_BYTES = 2 * 1024 * 1024;
    private static final Set<String> ALLOWED_EXECUTABLES = Set.of("mvn", "npm", "gradle");

    private final Path sandboxRoot;
    private final Path workspacesRoot;
    private final String authToken;
    private final int defaultTimeoutSeconds;
    private final Semaphore concurrencyLimiter;
    private final Map<String, PreviewInstance> previews = new ConcurrentHashMap<>();
    private final HttpClient previewClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public SandboxServer(Path sandboxRoot, String authToken, int defaultTimeoutSeconds, int maxConcurrent) {
        this(sandboxRoot, sandboxRoot.resolve("workspaces"), authToken, defaultTimeoutSeconds, maxConcurrent);
    }

    public SandboxServer(Path sandboxRoot, Path workspacesRoot, String authToken, int defaultTimeoutSeconds, int maxConcurrent) {
        this.sandboxRoot = sandboxRoot.toAbsolutePath().normalize();
        this.workspacesRoot = workspacesRoot.toAbsolutePath().normalize();
        this.authToken = authToken;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
        this.concurrencyLimiter = new Semaphore(Math.max(1, maxConcurrent));
    }

    public static void main(String[] args) throws Exception {
        String token = System.getenv("SANDBOX_AUTH_TOKEN");
        if (token == null || token.isBlank() || token.startsWith("change-this") || token.length() < 24) {
            throw new IllegalStateException("SANDBOX_AUTH_TOKEN must be configured (min 24 chars).");
        }
        int port = Integer.parseInt(envOrDefault("SANDBOX_PORT", "8090"));
        Path root = Paths.get(envOrDefault("SANDBOX_ROOT", "/tmp/velqon-sandbox"));
        Path workspaces = Paths.get(envOrDefault("SANDBOX_WORKSPACES_ROOT", "/var/velqon/workspaces"));
        Files.createDirectories(root);
        Files.createDirectories(workspaces);
        int timeout = Integer.parseInt(envOrDefault("SANDBOX_TIMEOUT_SECONDS", "120"));
        int maxConcurrent = Integer.parseInt(envOrDefault("SANDBOX_MAX_CONCURRENT", "2"));

        SandboxServer server = new SandboxServer(root, workspaces, token, timeout, maxConcurrent);
        HttpServer http = HttpServer.create(new InetSocketAddress(port), 0);
        http.createContext("/health", server::handleHealth);
        http.createContext("/execute", server::handleExecute);
        http.createContext("/preview/start", server::handlePreviewStart);
        http.createContext("/preview/stop", server::handlePreviewStop);
        http.createContext("/preview/status", server::handlePreviewStatus);
        http.createContext("/preview/proxy/", server::handlePreviewProxy);
        http.createContext("/workspace/delete", server::handleWorkspaceDelete);
        http.setExecutor(Executors.newFixedThreadPool(Math.max(4, maxConcurrent + 3)));
        http.start();
        System.out.println("VELQON SandboxServer listening on port " + port);
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        boolean writable = Files.isDirectory(sandboxRoot) && Files.isWritable(sandboxRoot)
                && Files.isDirectory(workspacesRoot) && Files.isWritable(workspacesRoot);
        if (!writable) {
            sendJson(exchange, 503, "{\"status\":\"DOWN\",\"reason\":\"Sandbox workspace not writable\"}");
            return;
        }
        sendJson(exchange, 200, "{\"status\":\"UP\"}");
    }

    private boolean isAuthorized(HttpExchange exchange) {
        String provided = exchange.getRequestHeaders().getFirst("X-Sandbox-Token");
        return provided != null && MessageDigest.isEqual(
                provided.getBytes(StandardCharsets.UTF_8),
                authToken.getBytes(StandardCharsets.UTF_8));
    }

    private void handlePreviewStart(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        if (!isAuthorized(exchange)) {
            sendJson(exchange, 401, "{\"error\":\"Unauthorized\"}");
            return;
        }
        try {
            byte[] bodyBytes = readLimited(exchange.getRequestBody(), MAX_TOTAL_BYTES + 65_536);
            ExecuteRequest req = parseExecuteRequest(new String(bodyBytes, StandardCharsets.UTF_8));
            String projectId = sanitizeExecutionId(req.executionId);
            PreviewInstance started = startPreviewInternal(projectId, req);
            sendJson(exchange, 200, previewToJson(started));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        } catch (Exception e) {
            sendJson(exchange, 500, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        }
    }

    private void handlePreviewStop(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        if (!isAuthorized(exchange)) {
            sendJson(exchange, 401, "{\"error\":\"Unauthorized\"}");
            return;
        }
        try {
            byte[] bodyBytes = readLimited(exchange.getRequestBody(), 16_384);
            Object parsed = new JsonParser(new String(bodyBytes, StandardCharsets.UTF_8)).parseValue();
            if (!(parsed instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Expected JSON object");
            }
            String projectId = sanitizeExecutionId(asString(map.get("projectId")));
            stopPreviewInternal(projectId);
            sendJson(exchange, 200, "{\"projectId\":\"" + escapeJson(projectId) + "\",\"stopped\":true}");
        } catch (Exception e) {
            sendJson(exchange, 400, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        }
    }

    private void handleWorkspaceDelete(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        if (!isAuthorized(exchange)) {
            sendJson(exchange, 401, "{\"error\":\"Unauthorized\"}");
            return;
        }
        try {
            byte[] bodyBytes = readLimited(exchange.getRequestBody(), 16_384);
            Object parsed = new JsonParser(new String(bodyBytes, StandardCharsets.UTF_8)).parseValue();
            if (!(parsed instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Expected JSON object");
            }
            String projectId = sanitizeExecutionId(asString(map.get("projectId")));
            stopPreviewInternal(projectId);
            Path workDir = workspacesRoot.resolve(projectId).normalize();
            if (!workDir.startsWith(workspacesRoot)) {
                throw new IllegalArgumentException("Invalid workspace path");
            }
            cleanupDir(workDir);
            sendJson(exchange, 200, "{\"projectId\":\"" + escapeJson(projectId) + "\",\"deleted\":true}");
        } catch (Exception e) {
            sendJson(exchange, 400, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        }
    }

    private void handlePreviewStatus(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        if (!isAuthorized(exchange)) {
            sendJson(exchange, 401, "{\"error\":\"Unauthorized\"}");
            return;
        }
        String query = exchange.getRequestURI().getRawQuery();
        String projectId = extractQueryParam(query, "projectId");
        if (projectId == null || projectId.isBlank()) {
            sendJson(exchange, 400, "{\"error\":\"projectId is required\"}");
            return;
        }
        String safeId = sanitizeExecutionId(projectId);
        PreviewInstance inst = previews.get(safeId);
        if (inst == null) {
            sendJson(exchange, 200, "{\"projectId\":\"" + escapeJson(safeId)
                    + "\",\"running\":false,\"healthy\":false,\"port\":0,\"mode\":\"NONE\",\"logs\":\"\",\"error\":\"Preview not started\"}");
            return;
        }
        sendJson(exchange, 200, previewToJson(inst));
    }

    private void handlePreviewProxy(HttpExchange exchange) throws IOException {
        if (!isAuthorized(exchange)) {
            sendJson(exchange, 401, "{\"error\":\"Unauthorized\"}");
            return;
        }
        String path = exchange.getRequestURI().getRawPath();
        String prefix = "/preview/proxy/";
        if (!path.startsWith(prefix)) {
            sendJson(exchange, 404, "{\"error\":\"Not found\"}");
            return;
        }
        String rest = path.substring(prefix.length());
        int slash = rest.indexOf('/');
        String rawId = slash >= 0 ? rest.substring(0, slash) : rest;
        String subPath = slash >= 0 ? rest.substring(slash) : "/";
        String safeId = sanitizeExecutionId(rawId);
        PreviewInstance inst = previews.get(safeId);
        if (inst == null || !inst.isRunning()) {
            sendJson(exchange, 503, "{\"error\":\"Preview is not running for project " + escapeJson(safeId) + "\"}");
            return;
        }
        String query = exchange.getRequestURI().getRawQuery();
        String targetUrl = "http://127.0.0.1:" + inst.port + subPath + (query != null && !query.isBlank() ? "?" + query : "");
        try {
            byte[] reqBody = readLimited(exchange.getRequestBody(), 1024 * 1024);
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(targetUrl))
                    .timeout(Duration.ofSeconds(15));
            String ct = exchange.getRequestHeaders().getFirst("Content-Type");
            if (ct != null && !ct.isBlank()) {
                rb.header("Content-Type", ct);
            }
            String method = exchange.getRequestMethod().toUpperCase();
            if ("POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method)) {
                rb.method(method, HttpRequest.BodyPublishers.ofByteArray(reqBody));
            } else {
                rb.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<byte[]> resp = previewClient.send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
            String respCt = resp.headers().firstValue("Content-Type").orElse("text/html; charset=utf-8");
            exchange.getResponseHeaders().set("Content-Type", respCt);
            byte[] out = resp.body() == null ? new byte[0] : resp.body();
            exchange.sendResponseHeaders(resp.statusCode(), out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        } catch (Exception e) {
            sendJson(exchange, 502, "{\"error\":\"Preview upstream error: " + escapeJson(e.getMessage()) + "\"}");
        }
    }

    private PreviewInstance startPreviewInternal(String projectId, ExecuteRequest req) throws IOException {
        stopPreviewInternal(projectId);
        Path workDir = workspacesRoot.resolve(projectId).normalize();
        if (!workDir.startsWith(workspacesRoot)) {
            throw new IllegalArgumentException("Invalid preview workspace path");
        }
        Files.createDirectories(workDir);
        if (req.files != null && !req.files.isEmpty()) {
            writeValidatedFiles(workDir, req.files);
        } else {
            try (var s = Files.list(workDir)) {
                if (s.findAny().isEmpty()) {
                    throw new IllegalArgumentException("Workspace has no files for project " + projectId);
                }
            }
        }

        Path backendDir = Files.exists(workDir.resolve("backend/pom.xml")) ? workDir.resolve("backend") : workDir;
        boolean hasPom = Files.exists(backendDir.resolve("pom.xml"));
        boolean hasPkg = Files.exists(workDir.resolve("package.json"));
        Path staticDir = resolveStaticWebRoot(workDir);
        String pomContent = hasPom ? Files.readString(backendDir.resolve("pom.xml"), StandardCharsets.UTF_8) : "";
        String pkgContent = hasPkg ? Files.readString(workDir.resolve("package.json"), StandardCharsets.UTF_8) : "";

        int port = findFreeLoopbackPort();
        StringBuffer logs = new StringBuffer();

        if (req.command != null && !req.command.isBlank() && !"auto".equalsIgnoreCase(req.command.trim())) {
            List<String> tokens = parseAndValidateCommand(req.command);
            return launchPreviewProcess(projectId, backendDir, port, "CUSTOM_PROCESS", tokens, logs);
        }
        if (hasPom && pomContent.contains("spring-boot-starter-web")) {
            Path frontendDir = workDir.resolve("frontend");
            if (Files.exists(frontendDir.resolve("package.json"))) {
                buildReactFrontendOffline(frontendDir, backendDir.resolve("src/main/resources/static"), logs);
            }
            List<String> tokens = List.of("mvn", "-o", "-q", "spring-boot:run", "-Dspring-boot.run.arguments=--server.port=" + port);
            return launchPreviewProcess(projectId, backendDir, port, "SPRING_BOOT", tokens, logs);
        }
        if (hasPkg && (pkgContent.contains("\"start\"") || pkgContent.contains("\"dev\""))) {
            List<String> tokens = pkgContent.contains("\"start\"")
                    ? List.of("npm", "start")
                    : List.of("npm", "run", "dev");
            return launchPreviewProcess(projectId, workDir, port, "NODE_APP", tokens, logs);
        }
        if (staticDir != null) {
            HttpServer staticServer = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            staticServer.createContext("/", ex -> serveStaticFile(staticDir, ex));
            staticServer.setExecutor(Executors.newFixedThreadPool(2));
            staticServer.start();
            logs.append("[VELQON Preview] Serving static files from ").append(workDir.relativize(staticDir).toString().isEmpty() ? "." : workDir.relativize(staticDir)).append(" on 127.0.0.1:").append(port);
            PreviewInstance inst = new PreviewInstance(projectId, workDir, port, "STATIC_WEB", null, staticServer, logs, "");
            previews.put(projectId, inst);
            return inst;
        }
        logs.append("[VELQON Preview] No web entrypoint (spring-boot-starter-web, npm start/dev, or index.html) found in project.");
        PreviewInstance nonWeb = new PreviewInstance(projectId, workDir, 0, "LIBRARY_ONLY", null, null, logs, "No HTTP entrypoint found in generated project.");
        previews.put(projectId, nonWeb);
        return nonWeb;
    }

    private void buildReactFrontendOffline(Path frontendDir, Path staticTargetDir, StringBuffer logs) throws IOException {
        Path cachedModules = Path.of("/opt/react-cache/node_modules");
        Path localModules = frontendDir.resolve("node_modules");
        if (!Files.exists(localModules) && Files.isDirectory(cachedModules)) {
            Files.createSymbolicLink(localModules, cachedModules);
            logs.append("[VELQON Preview] Linked offline React/Vite dependencies.\n");
        }
        ProcessBuilder pb = new ProcessBuilder("npm", "run", "build");
        pb.directory(frontendDir.toFile());
        pb.redirectErrorStream(true);
        configureMinimalEnvironment(pb.environment());
        Process proc = pb.start();
        try (InputStream is = proc.getInputStream()) {
            String buildOut = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            if (logs.length() < MAX_OUTPUT_CHARS) {
                logs.append(buildOut).append("\n");
            }
        }
        try {
            boolean finished = proc.waitFor(60, TimeUnit.SECONDS);
            if (!finished || proc.exitValue() != 0) {
                if (!finished) proc.destroyForcibly();
                throw new IOException("React frontend build failed (exit=" + (finished ? proc.exitValue() : -1) + "): " + logs);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while building React frontend", e);
        }
        Path distDir = frontendDir.resolve("dist");
        if (Files.isDirectory(distDir)) {
            copyDirectory(distDir, staticTargetDir);
            logs.append("[VELQON Preview] Copied React build output to src/main/resources/static.\n");
        }
    }

    private void copyDirectory(Path source, Path target) throws IOException {
        Files.createDirectories(target);
        try (var stream = Files.walk(source)) {
            for (Path srcPath : stream.toList()) {
                Path rel = source.relativize(srcPath);
                Path dstPath = target.resolve(rel);
                if (Files.isDirectory(srcPath)) {
                    Files.createDirectories(dstPath);
                } else {
                    Files.copy(srcPath, dstPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private PreviewInstance launchPreviewProcess(
            String projectId, Path workDir, int port, String mode, List<String> tokens, StringBuffer logs
    ) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(tokens);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        configureMinimalEnvironment(pb.environment());
        pb.environment().put("PORT", String.valueOf(port));
        pb.environment().put("SERVER_PORT", String.valueOf(port));
        Process proc = pb.start();

        Thread reader = new Thread(() -> {
            try (InputStream is = proc.getInputStream()) {
                byte[] buf = new byte[1024];
                int n;
                while ((n = is.read(buf)) != -1) {
                    if (logs.length() < MAX_OUTPUT_CHARS) {
                        logs.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                    }
                }
            } catch (IOException ignored) {}
        }, "preview-log-" + projectId);
        reader.setDaemon(true);
        reader.start();

        boolean healthy = false;
        long waitMs = "SPRING_BOOT".equals(mode) ? 45_000L : 15_000L;
        long deadline = System.currentTimeMillis() + waitMs;
        while (System.currentTimeMillis() < deadline) {
            if (!proc.isAlive()) break;
            if (isLoopbackPortOpen(port)) {
                healthy = true;
                break;
            }
            try { Thread.sleep(350); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        String err = healthy ? "" : (proc.isAlive() ? "Application started but port did not become ready within 15s" : "Application exited early (exit=" + proc.exitValue() + ")");
        PreviewInstance inst = new PreviewInstance(projectId, workDir, port, mode, proc, null, logs, err);
        previews.put(projectId, inst);
        return inst;
    }

    private void stopPreviewInternal(String projectId) {
        PreviewInstance existing = previews.remove(projectId);
        if (existing != null) {
            if (existing.process != null && existing.process.isAlive()) {
                destroyProcessTree(existing.process);
            }
            if (existing.staticServer != null) {
                existing.staticServer.stop(0);
            }
        }
    }

    private static Path resolveStaticWebRoot(Path workDir) {
        List<Path> candidates = List.of(
                workDir,
                workDir.resolve("public"),
                workDir.resolve("dist"),
                workDir.resolve("src/main/resources/static")
        );
        for (Path dir : candidates) {
            if (Files.isRegularFile(dir.resolve("index.html"))) {
                return dir;
            }
        }
        return null;
    }

    private static void serveStaticFile(Path root, HttpExchange ex) throws IOException {
        String rawPath = ex.getRequestURI().getPath();
        String rel = (rawPath == null || rawPath.equals("/") || rawPath.isBlank()) ? "index.html" : rawPath.replaceFirst("^/+", "");
        Path target = root.resolve(rel).normalize();
        if (!target.startsWith(root) || !Files.isRegularFile(target)) {
            target = root.resolve("index.html");
        }
        if (!Files.isRegularFile(target)) {
            byte[] nf = "Not Found".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, nf.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(nf); }
            return;
        }
        String name = target.getFileName().toString().toLowerCase();
        String ct = name.endsWith(".html") ? "text/html; charset=utf-8"
                : name.endsWith(".js") ? "application/javascript; charset=utf-8"
                : name.endsWith(".css") ? "text/css; charset=utf-8"
                : name.endsWith(".json") ? "application/json; charset=utf-8"
                : "application/octet-stream";
        byte[] bytes = Files.readAllBytes(target);
        ex.getResponseHeaders().set("Content-Type", ct);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static void writeValidatedFiles(Path workDir, List<FileEntry> files) throws IOException {
        int totalBytes = 0;
        if (files.size() > MAX_FILES) {
            throw new IllegalArgumentException("Too many files: " + files.size());
        }
        for (FileEntry file : files) {
            if (file.path == null || file.path.isBlank() || file.path.startsWith("/") || file.path.contains("..")) {
                throw new IllegalArgumentException("Unsafe file path: " + file.path);
            }
            Path target = workDir.resolve(file.path).normalize();
            if (!target.startsWith(workDir) || Files.isSymbolicLink(target)) {
                throw new IllegalArgumentException("Path escapes workspace: " + file.path);
            }
            byte[] contentBytes = (file.content == null ? "" : file.content).getBytes(StandardCharsets.UTF_8);
            totalBytes += contentBytes.length;
            if (totalBytes > MAX_TOTAL_BYTES) {
                throw new IllegalArgumentException("Workspace payload exceeds size limit");
            }
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
                if (!target.getParent().toRealPath().startsWith(workDir.toRealPath())) {
                    throw new IllegalArgumentException("Parent directory escapes workspace: " + file.path);
                }
            }
            Files.write(target, contentBytes);
        }
    }

    private static int findFreeLoopbackPort() throws IOException {
        try (ServerSocket s = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            return s.getLocalPort();
        }
    }

    private static boolean isLoopbackPortOpen(int port) {
        if (port <= 0) return false;
        try (Socket s = new Socket("127.0.0.1", port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String extractQueryParam(String query, String key) {
        if (query == null) return null;
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(key)) {
                return part.substring(eq + 1);
            }
        }
        return null;
    }

    private String previewToJson(PreviewInstance inst) {
        boolean running = inst.isRunning();
        boolean healthy = inst.staticServer != null || (running && isLoopbackPortOpen(inst.port));
        return "{\"projectId\":\"" + escapeJson(inst.projectId) + "\""
                + ",\"running\":" + running
                + ",\"healthy\":" + healthy
                + ",\"port\":" + inst.port
                + ",\"mode\":\"" + escapeJson(inst.mode) + "\""
                + ",\"logs\":\"" + escapeJson(inst.logs.toString()) + "\""
                + ",\"error\":\"" + escapeJson(inst.error) + "\"}";
    }

    private static final class PreviewInstance {
        final String projectId;
        final Path workDir;
        final int port;
        final String mode;
        final Process process;
        final HttpServer staticServer;
        final StringBuffer logs;
        final String error;

        PreviewInstance(String projectId, Path workDir, int port, String mode, Process process,
                        HttpServer staticServer, StringBuffer logs, String error) {
            this.projectId = projectId;
            this.workDir = workDir;
            this.port = port;
            this.mode = mode;
            this.process = process;
            this.staticServer = staticServer;
            this.logs = logs;
            this.error = error == null ? "" : error;
        }

        boolean isRunning() {
            return staticServer != null || (process != null && process.isAlive());
        }
    }

    private void handleExecute(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String provided = exchange.getRequestHeaders().getFirst("X-Sandbox-Token");
        if (provided == null || !MessageDigest.isEqual(
                provided.getBytes(StandardCharsets.UTF_8),
                authToken.getBytes(StandardCharsets.UTF_8))) {
            sendJson(exchange, 401, "{\"error\":\"Unauthorized\"}");
            return;
        }

        if (!concurrencyLimiter.tryAcquire()) {
            sendJson(exchange, 429, "{\"error\":\"Sandbox capacity reached\"}");
            return;
        }

        String executionDirName = null;
        try {
            byte[] bodyBytes = readLimited(exchange.getRequestBody(), MAX_TOTAL_BYTES + 65_536);
            String body = new String(bodyBytes, StandardCharsets.UTF_8);
            ExecuteRequest req = parseExecuteRequest(body);
            executionDirName = sanitizeExecutionId(req.executionId) + "-" + UUID.randomUUID().toString().substring(0, 8);
            ExecuteResult result = executeIsolated(executionDirName, req);
            sendJson(exchange, 200, toJson(result));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 400, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        } catch (Exception e) {
            sendJson(exchange, 500, "{\"error\":\"" + escapeJson(e.getMessage()) + "\"}");
        } finally {
            if (executionDirName != null) {
                cleanupDir(sandboxRoot.resolve(executionDirName));
            }
            concurrencyLimiter.release();
        }
    }

    private ExecuteResult executeIsolated(String dirName, ExecuteRequest req) {
        Path workDir = sandboxRoot.resolve(dirName).normalize();
        if (!workDir.startsWith(sandboxRoot)) {
            throw new IllegalArgumentException("Invalid execution workspace path");
        }
        try {
            Files.createDirectories(workDir);
            int totalBytes = 0;
            if (req.files.size() > MAX_FILES) {
                throw new IllegalArgumentException("Too many files: " + req.files.size());
            }
            for (FileEntry file : req.files) {
                if (file.path == null || file.path.isBlank() || file.path.startsWith("/") || file.path.contains("..")) {
                    throw new IllegalArgumentException("Unsafe file path: " + file.path);
                }
                Path target = workDir.resolve(file.path).normalize();
                if (!target.startsWith(workDir)) {
                    throw new IllegalArgumentException("Path escapes workspace: " + file.path);
                }
                byte[] contentBytes = (file.content == null ? "" : file.content).getBytes(StandardCharsets.UTF_8);
                totalBytes += contentBytes.length;
                if (totalBytes > MAX_TOTAL_BYTES) {
                    throw new IllegalArgumentException("Workspace payload exceeds size limit");
                }
                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                Files.write(target, contentBytes);
            }

            Path execDir = (!Files.exists(workDir.resolve("pom.xml")) && Files.exists(workDir.resolve("backend/pom.xml")))
                    ? workDir.resolve("backend")
                    : workDir;
            StringBuffer preBuildLogs = new StringBuffer();
            if (Files.exists(workDir.resolve("frontend/package.json"))) {
                buildReactFrontendOffline(workDir.resolve("frontend"), execDir.resolve("src/main/resources/static"), preBuildLogs);
            }

            List<String> tokens = parseAndValidateCommand(req.command);
            ProcessBuilder pb = new ProcessBuilder(tokens);
            pb.directory(execDir.toFile());
            pb.redirectErrorStream(true);
            configureMinimalEnvironment(pb.environment());

            int timeout = req.timeoutSeconds > 0 ? Math.min(req.timeoutSeconds, 300) : defaultTimeoutSeconds;
            long startMs = System.currentTimeMillis();
            Process process = pb.start();
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (output.length() > MAX_OUTPUT_CHARS) {
                output = output.substring(output.length() - MAX_OUTPUT_CHARS);
            }
            long durationMs = System.currentTimeMillis() - startMs;

            if (!finished) {
                destroyProcessTree(process);
                return new ExecuteResult(false, -1, output + "\n[SANDBOX TIMEOUT]", durationMs, "");
            }

            int exitCode = process.exitValue();
            String jacocoCsv = readJacocoCsv(execDir);
            String combinedOutput = preBuildLogs.isEmpty() ? output : (preBuildLogs + "\n" + output);
            return new ExecuteResult(exitCode == 0, exitCode, combinedOutput, durationMs, jacocoCsv);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ExecuteResult(false, -1, "Sandbox execution interrupted", 0L, "");
        } catch (Exception e) {
            return new ExecuteResult(false, -1, "Sandbox execution error: " + e.getMessage(), 0L, "");
        }
    }

    static String readJacocoCsv(Path workDir) {
        if (workDir == null || !Files.exists(workDir)) {
            return "";
        }
        try {
            Path realWorkDir = workDir.toRealPath();
            Path csv = realWorkDir.resolve("target/site/jacoco/jacoco.csv");
            if (Files.isSymbolicLink(csv)) {
                throw new IllegalArgumentException("Symlink not allowed for JaCoCo CSV");
            }
            if (!Files.exists(csv, LinkOption.NOFOLLOW_LINKS)) {
                return "";
            }
            Path realCsv = csv.toRealPath();
            if (!realCsv.startsWith(realWorkDir)) {
                throw new IllegalArgumentException("JaCoCo CSV escapes execution workspace");
            }
            if (!Files.isRegularFile(realCsv, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("JaCoCo CSV must be a regular file");
            }
            return Files.readString(realCsv, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (IOException e) {
            return "";
        }
    }

    static List<String> parseAndValidateCommand(String command) {
        if (command == null || command.isBlank()) {
            return List.of("mvn", "-o", "test");
        }
        String trimmed = command.trim();
        if (trimmed.matches(".*[;&|`$<>\\n\\r].*")) {
            throw new IllegalArgumentException("Unsafe characters in command");
        }
        List<String> rawTokens = List.of(trimmed.split("\\s+"));
        if (rawTokens.isEmpty() || !ALLOWED_EXECUTABLES.contains(rawTokens.get(0))) {
            throw new IllegalArgumentException("Command executable not allowed");
        }
        if ("mvn".equals(rawTokens.get(0))) {
            List<String> enforced = new ArrayList<>();
            enforced.add("mvn");
            enforced.add("-o");
            for (int i = 1; i < rawTokens.size(); i++) {
                String tok = rawTokens.get(i);
                if ("-o".equals(tok) || "--offline".equals(tok)) {
                    continue;
                }
                String lower = tok.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("offline=false")
                        || lower.startsWith("-dmaven.repo.local")
                        || "-s".equals(lower) || "--settings".equals(lower)
                        || "-gs".equals(lower) || "--global-settings".equals(lower)) {
                    throw new IllegalArgumentException("Disallowed Maven argument: " + tok);
                }
                enforced.add(tok);
            }
            if (enforced.size() == 2) {
                enforced.add("test");
            }
            return List.copyOf(enforced);
        }
        return rawTokens;
    }

    private void configureMinimalEnvironment(Map<String, String> env) {
        String path = env.getOrDefault("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        String javaHome = env.get("JAVA_HOME");
        String mavenHome = env.get("MAVEN_HOME");
        env.clear();
        env.put("PATH", path);
        env.put("HOME", System.getProperty("user.home", "/home/sandbox"));
        env.put("MAVEN_OPTS", "-Xmx512m -XX:ActiveProcessorCount=1");
        if (javaHome != null && !javaHome.isBlank()) {
            env.put("JAVA_HOME", javaHome);
        }
        if (mavenHome != null && !mavenHome.isBlank()) {
            env.put("MAVEN_HOME", mavenHome);
        }
    }

    private void destroyProcessTree(Process process) {
        try {
            process.descendants().forEach(ProcessHandle::destroy);
        } catch (Exception ignored) {
        }
        process.destroy();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                try {
                    process.descendants().forEach(ProcessHandle::destroyForcibly);
                } catch (Exception ignored) {
                }
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    private void cleanupDir(Path dir) {
        try {
            if (!Files.exists(dir)) {
                return;
            }
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                    }
                });
            }
        } catch (Exception ignored) {
        }
    }

    private static String sanitizeExecutionId(String id) {
        if (id == null || !id.matches("[a-zA-Z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid executionId");
        }
        return id;
    }

    private static byte[] readLimited(InputStream is, int maxBytes) throws IOException {
        byte[] all = is.readNBytes(maxBytes + 1);
        if (all.length > maxBytes) {
            throw new IllegalArgumentException("Request body exceeds maximum allowed size");
        }
        return all;
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String envOrDefault(String key, String def) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? def : val.trim();
    }

    private static String toJson(ExecuteResult r) {
        return "{"
                + "\"passed\":" + r.passed + ","
                + "\"exitCode\":" + r.exitCode + ","
                + "\"output\":\"" + escapeJson(r.output) + "\","
                + "\"durationMs\":" + r.durationMs + ","
                + "\"jacocoCsv\":\"" + escapeJson(r.jacocoCsv) + "\""
                + "}";
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    // Minimal strict JSON parser for ExecuteRequest
    private static ExecuteRequest parseExecuteRequest(String json) {
        Object parsed = new JsonParser(json).parseValue();
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Expected JSON object");
        }
        String executionId = asString(map.get("executionId"));
        String command = map.get("command") == null ? "mvn test" : asString(map.get("command"));
        int timeout = map.get("timeoutSeconds") instanceof Number n ? n.intValue() : 120;
        Object filesObj = map.get("files");
        if (!(filesObj instanceof List<?> rawList)) {
            throw new IllegalArgumentException("files must be an array");
        }
        List<FileEntry> files = new ArrayList<>();
        for (Object item : rawList) {
            if (!(item instanceof Map<?, ?> fMap)) {
                throw new IllegalArgumentException("Each file entry must be an object");
            }
            files.add(new FileEntry(asString(fMap.get("path")), asString(fMap.get("content"))));
        }
        return new ExecuteRequest(executionId, command, timeout, files);
    }

    private static String asString(Object o) {
        if (o == null) return "";
        if (o instanceof String s) return s;
        throw new IllegalArgumentException("Expected string value");
    }

    private record FileEntry(String path, String content) {}
    private record ExecuteRequest(String executionId, String command, int timeoutSeconds, List<FileEntry> files) {}
    private record ExecuteResult(boolean passed, int exitCode, String output, long durationMs, String jacocoCsv) {}

    private static final class JsonParser {
        private final String s;
        private int pos = 0;

        JsonParser(String s) {
            this.s = s;
        }

        Object parseValue() {
            skipWs();
            if (pos >= s.length()) throw new IllegalArgumentException("Unexpected end of JSON");
            char c = s.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't', 'f' -> parseBoolean();
                case 'n' -> parseNull();
                default -> {
                    if (c == '-' || Character.isDigit(c)) yield parseNumber();
                    throw new IllegalArgumentException("Unexpected JSON char at " + pos);
                }
            };
        }

        Map<String, Object> parseObject() {
            pos++;
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            skipWs();
            if (peek('}')) { pos++; return map; }
            while (true) {
                skipWs();
                if (!peek('"')) throw new IllegalArgumentException("Expected string key at " + pos);
                String key = parseString();
                skipWs();
                expect(':');
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (peek('}')) { pos++; return map; }
                expect(',');
            }
        }

        List<Object> parseArray() {
            pos++;
            List<Object> list = new ArrayList<>();
            skipWs();
            if (peek(']')) { pos++; return list; }
            while (true) {
                list.add(parseValue());
                skipWs();
                if (peek(']')) { pos++; return list; }
                expect(',');
            }
        }

        String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= s.length()) throw new IllegalArgumentException("Unterminated escape");
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > s.length()) throw new IllegalArgumentException("Invalid unicode escape");
                            sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                            pos += 4;
                        }
                        default -> throw new IllegalArgumentException("Invalid escape: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }

        Number parseNumber() {
            int start = pos;
            if (s.charAt(pos) == '-') pos++;
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            return Long.parseLong(s.substring(start, pos));
        }

        Boolean parseBoolean() {
            if (s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            throw new IllegalArgumentException("Invalid boolean at " + pos);
        }

        Object parseNull() {
            if (s.startsWith("null", pos)) { pos += 4; return null; }
            throw new IllegalArgumentException("Invalid null at " + pos);
        }

        void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }

        boolean peek(char c) {
            return pos < s.length() && s.charAt(pos) == c;
        }

        void expect(char c) {
            if (pos >= s.length() || s.charAt(pos) != c) {
                throw new IllegalArgumentException("Expected '" + c + "' at " + pos);
            }
            pos++;
        }
    }
}
