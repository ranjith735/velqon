# VELQON — Architecture, LLM, Pipeline, Persistence, Frontend & Scalability Audit

## A. Architecture & Application Structure
- **Findings**:
  - **PASS**: Clean Spring Boot 3.4.1 / Java 21 layered structure (`controller` → `service` → `repository` → `model`, plus `llm`, `sandbox`, `security`, `evaluation`).
  - **PASS**: Consistent JSON `{"error": ...}` `@ExceptionHandler` in `AuthController` and `PipelineController` for `IllegalArgumentException` / `IllegalStateException`.
  - **MEDIUM** — `VelqonProperties.Llm.provider` defaults to `"anthropic"` (`VelqonProperties.java:34`, `application.yml:13`), while `docker-compose.yml` defaults `LLM_PROVIDER` to `gemini`. Running the JAR outside Compose without `LLM_PROVIDER=gemini` silently selects `AnthropicLlmClient`.
  - **MEDIUM** — `PipelineService.java` (585 lines) mixes legacy single-solution pipeline methods (`analyze`, `generate`, `runTests`, `debug`, `review`, `securityScan`) with multi-solution orchestration (`executeSolution`, `initSolutions`, `selectSolution`), ZIP export, and JaCoCo XML/CSV parsing.
  - **MEDIUM** — `CorsConfig.java` hardcodes `http://localhost:5173` and `http://127.0.0.1:5173` rather than reading from configuration.

## C. AI / LLM Integration
- **PASS (`GeminiLlmClient.java`)**:
  - Uses `x-goog-api-key` header, `responseMimeType: "application/json"`, configurable `maxOutputTokens` (`8192`) and `timeoutSeconds` (`60`).
  - Retries `429`, `500`, `502`, `503`, and `IOException` with exponential backoff + jitter (`1500 ms` to `20000 ms`, `maxRetries=4`) and respects integer `Retry-After` headers.
  - Detects permanent quota exhaustion (`isQuotaExhausted`), `MAX_TOKENS` truncation (`finishReason=MAX_TOKENS`), and redacts `apiKey` from error messages.
- **PASS (`ResponseValidator.java`)**:
  - Strips markdown fences, detects truncated JSON and unexpected root arrays, extracts JSON objects from surrounding prose, validates safe relative file paths, and rejects malformed `<artifactId>junit.jupiter</artifactId>` in `pom.xml`.
- **MEDIUM (`AnthropicLlmClient.java`)**:
  - Lacks retry/exponential backoff on `429`/`529`/`5xx` and does not sanitize `response.body()` before throwing `IllegalStateException`. (*Live Anthropic execution: `NOT VERIFIED`.*)
- **MEDIUM (`GeminiLlmClient.java`)**:
  - No cross-request circuit breaker: during sustained Gemini `503` spikes, every benchmark/project call still waits through all 5 attempts (~70–100s).
- **MEDIUM (`PromptLogDocument`)**:
  - Full prompts (containing user requirements and generated source) and full LLM responses are persisted unencrypted in MongoDB `prompt_logs` without retention/TTL.

## D. Multi-Agent Pipeline
- **PASS**: Stage ordering in `AsyncPipelineService.runMultiSolutionTask` and `PipelineService.executeSolution`:
  `Analyze (Architect)` → `Generate (Coder, 3 strategies)` → `Test (SandboxRunner)` → `Debug loop (Coder/Tester alternating, max 3 retries)` → `JaCoCo coverage` → `Docs (Architect)` → `AI Review (Reviewer)` → `Security Scan`.
- **PASS**: `SecurityContext` propagation: `AsyncPipelineService` captures `Authentication` on enqueue and calls `applySecurityContext(auth)` on the worker thread, clearing it in `finally`.
- **PASS**: Duplicate execution prevention: `activeProjects.add(projectId)` prevents concurrent runs on the same project.
- **PASS**: Individual solution retry (`/solutions/{solutionId}/retry`) and solution isolation (`sandboxId = projectId + "-" + solutionId`) work cleanly.
- **HIGH** — `PipelineService.deploy()` allows self-approval (`deploy(id, true)`) without prior review approval and does not verify `aiReviewJson` has `"approved": true`.

## G. Database & Persistence (MongoDB)
- **CRITICAL**: `mongo:7` in `docker-compose.yml` has no authentication enabled and exposes `27017:27017`.
- **MEDIUM — Zero Secondary Indexes**: None of the `@Document` models (`Project`, `UserDocument`, `PromptLogDocument`, `ArtifactDocument`, `TestRunDocument`, `DeploymentDocument`) define `@Indexed` or `@CompoundIndex`. Queries like `findByUserIdOrderByUpdatedAtDesc` and `findByProjectIdOrderByCreatedAtDesc` will perform collection scans at scale.
- **MEDIUM — Unbounded Document Growth**: `Project` embeds all 3 `SolutionCandidate`s (each containing full file contents, `lastTestOutput`, `documentationMarkdown`, `aiReviewJson`), risking MongoDB's 16MB BSON document limit on larger projects; `prompt_logs` and `artifacts` have no TTL/cleanup policy.
- **MEDIUM — Non-Atomic Token Accounting**: `ContextStoreService.recordTokenUsage` does `findById` → `setTokensUsed` → `save` rather than atomic `$inc`, creating a race condition if concurrent jobs run for the same user.

## H. Frontend & User Experience (`App.jsx`, `CodeExplorer.jsx`, `index.css`)
- **PASS**: Login/register, project history sidebar, active project refresh persistence (`localStorage`), one-click "Generate Multiple Solutions", live SSE progress, 3-solution comparison, Code Explorer, docs/review views, ZIP download, dark/light theme, and responsive layout are implemented.
- **HIGH (`frontend/Dockerfile`)**: Runs `npm run preview` (`vite preview --host 0.0.0.0 --port 5173`) instead of serving the built `dist/` bundle via Nginx or a production static server.
- **HIGH (`App.jsx:161`)**: Passes JWT in SSE URL `?token=...` and stores JWT in `localStorage`.
- **MEDIUM (`App.jsx:228-238`)**: Subscribes to SSE before `POST /run-multi` completes; if `es` errors transiently (network blip), `subscribeSse` has no `es.onerror` reconnection/error handler to clear `loading` state.
- **NOT VERIFIED**: Live browser console errors and visual rendering across mobile/desktop viewports were not executed in a browser during this read-only audit.

## J. Performance & Scalability
- **MEDIUM — Fixed Thread Pool (`AsyncPipelineService.java:24`)**: `Executors.newFixedThreadPool(4)` with an unbounded queue; `runMultiSolutionTask` executes the 3 solutions **sequentially** inside a single worker thread (average ~88s per benchmark, 3 solutions can take 3–6+ minutes per project).
- **MEDIUM — Unbounded In-Memory Maps**: `AsyncPipelineService.jobs` (`ConcurrentHashMap`) is never pruned/evicted and is lost on backend restart.
- **MEDIUM — Infinite SSE Timeout**: `new SseEmitter(0L)` with no periodic heartbeat can leave stale connections open or be dropped silently by reverse proxies.
- **MEDIUM — No Docker Resource Limits**: `docker-compose.yml` defines no `cpus`, `mem_limit`, or `healthcheck` for `mongo`, `backend`, or `frontend`.
- **PASS — Maven Cache**: `backend/Dockerfile` pre-populates `/root/.m2` via `mvn dependency:go-offline -B` and copies `/root/.m2` into the runtime image, avoiding repeated Maven Central downloads during sandbox tests.
