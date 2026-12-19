# VELQON — Security Audit

## Summary of Security Findings

| ID | Area | Severity | Component | Summary |
|---|---|---|---|---|
| SEC-01 | Sandbox Isolation | **CRITICAL** | `SandboxRunner.java`, `backend/Dockerfile` | Untrusted LLM code executes as `root` inside the `backend` container with network & filesystem access |
| SEC-02 | JWT Secret | **CRITICAL** | `application.yml`, `VelqonProperties.java`, `docker-compose.yml` | Hardcoded dev `JWT_SECRET` fallback used when `JWT_SECRET` is not passed in Compose |
| SEC-03 | Committed Secret | **CRITICAL** | `.env.example` | Non-placeholder `ANTHROPIC_API_KEY` value committed on line 4 |
| SEC-04 | Database Auth | **CRITICAL** | `docker-compose.yml` | MongoDB `mongo:7` runs without authentication and exposes `27017:27017` |
| SEC-05 | IDOR / Ownership | **HIGH** | `AsyncPipelineService.java`, `PipelineService.java` | `getJobStatus()` lacks ownership check; `listAll()` / `findProject()` have unsafe fallbacks |
| SEC-06 | Endpoint AuthZ | **HIGH** | `EvaluationController.java`, `SecurityConfig.java` | Any authenticated user can trigger `POST /api/evaluate` and exhaust Gemini quota |
| SEC-07 | Token Exposure | **HIGH** | `JwtAuthFilter.java`, `App.jsx` | `?token=` accepted on all endpoints (not just SSE) and stored in `localStorage` |
| SEC-08 | Auth Rate Limit | **HIGH** | `AuthController.java` | No rate limiting or brute-force protection on `/login` and `/register` |
| SEC-09 | Approval Gate | **HIGH** | `PipelineService.java` | `deploy(id, true)` self-approves `reviewApproved` without prior review; ignores `aiReviewJson.approved` |
| SEC-10 | CORS & Scanner | **MEDIUM** | `CorsConfig.java`, `SecurityScanner.java` | Hardcoded `localhost` CORS; `SecurityScanner` only checks 5 regex rules (no CVE/AST scan) |

---

## Detailed Findings

### SEC-01 — Untrusted Code Executes Inside Backend Container as `root`
- **Area**: Sandbox and generated code execution (Area E)
- **Risk level**: **CRITICAL**
- **Exact file or component**: `velqon/backend/src/main/java/com/velqon/sandbox/SandboxRunner.java` (lines 48–85), `velqon/backend/Dockerfile` (lines 8–13)
- **Evidence**: `SandboxRunner.runTests` spawns `ProcessBuilder(tokens)` directly inside `velqon-backend-1`. `backend/Dockerfile` has no `USER` directive, so `app.jar` and child `mvn`/`npm`/`gradle` processes run as `root`.
- **Actual impact**: Generated code or `pom.xml` plugins can read `/proc/1/environ` (exposing `GEMINI_API_KEY`, `JWT_SECRET`, `SPRING_DATA_MONGODB_URI`), connect to `mongo:27017`, make arbitrary outbound network requests, or exhaust container RAM/CPU.
- **Why it matters**: Timeout protection (`waitFor(120s)`) does not provide security isolation against malicious or buggy generated code.
- **Recommended minimal corrective action**: Run untrusted builds/tests in ephemeral, non-root, `--network=none`, memory/CPU/PID-limited Docker/microVM sandboxes; add a non-root `USER` to `backend/Dockerfile`.

### SEC-02 — Hardcoded Fallback `JWT_SECRET` Active in Docker Compose
- **Area**: Authentication and authorization (Area B)
- **Risk level**: **CRITICAL**
- **Exact file or component**: `velqon/backend/src/main/resources/application.yml` (line 36), `velqon/backend/src/main/java/com/velqon/config/VelqonProperties.java` (line 108), `velqon/docker-compose.yml` (lines 14–23)
- **Evidence**: `application.yml` specifies `jwt-secret: ${JWT_SECRET:velqon-dev-secret-key-must-be-at-least-32-bytes-long}`, and `docker-compose.yml` does not pass `JWT_SECRET` to `backend`.
- **Actual impact**: Tokens in the running Docker stack are signed with a publicly known key, allowing complete authentication bypass via forged JWTs.
- **Why it matters**: Any user or attacker can impersonate any account.
- **Recommended minimal corrective action**: Remove the default fallback in `application.yml`/`VelqonProperties` (fail fast on startup if `JWT_SECRET` is missing/short) and pass `JWT_SECRET` in `docker-compose.yml`.

### SEC-03 — Non-Placeholder API Key Committed in `.env.example`
- **Area**: Secrets management (Area B / F)
- **Risk level**: **CRITICAL**
- **Exact file or component**: `velqon/.env.example` (line 4)
- **Evidence**: Line 4 contains a non-placeholder `ANTHROPIC_API_KEY` string (`AQ.Ab8...`) instead of `your-anthropic-api-key-here`.
- **Actual impact**: Credential leakage in version control.
- **Why it matters**: Committed credentials can be harvested from repository history.
- **Recommended minimal corrective action**: Revoke/rotate the exposed key and replace line 4 in `.env.example` with a placeholder value.

### SEC-04 — Unauthenticated MongoDB Exposed on Port `27017`
- **Area**: Database and persistence (Area G)
- **Risk level**: **CRITICAL**
- **Exact file or component**: `velqon/docker-compose.yml` (lines 2–7, 15)
- **Evidence**: `mongo:7` has no `MONGO_INITDB_ROOT_USERNAME`/`MONGO_INITDB_ROOT_PASSWORD` and publishes `"27017:27017"`.
- **Actual impact**: Anyone able to reach host port `27017` (or any generated code inside `backend`) can read/modify/drop `users`, `projects`, `prompt_logs`, and `deployments`.
- **Why it matters**: Exposes user accounts, password hashes, prompts, and generated IP without authentication.
- **Recommended minimal corrective action**: Enable MongoDB authentication, use an authenticated connection URI, and remove the public `27017:27017` port mapping in production.

### SEC-05 — IDOR & Ownership Fallback Gaps
- **Area**: Authentication and authorization (Area B)
- **Risk level**: **HIGH**
- **Exact file or component**: `AsyncPipelineService.java` (lines 87–93), `PipelineController.java` (lines 130–133), `PipelineService.java` (lines 90–98, 572–584)
- **Evidence**:
  - `GET /api/projects/jobs/{jobId}` calls `asyncPipelineService.getJobStatus(jobId)` with zero user/ownership validation.
  - `PipelineService.listAll()` falls back to `projectRepository.findAll()` if `findUserByUsername(auth.getName())` is empty.
  - `PipelineService.findProject()` skips ownership verification when `project.getUserId() == null` or `findUserByUsername` is empty.
- **Actual impact**: Cross-user data access if a `jobId` is guessed/leaked or if a user record is missing/legacy.
- **Why it matters**: Breaks multi-tenant isolation.
- **Recommended minimal corrective action**: Store `userId` (or `username`) on `JobStatus` and verify caller ownership in `getJobStatus`; return empty list in `listAll()` if user is missing; deny access in `findProject()` if `project.getUserId()` is null or caller user is not found.

### SEC-06 — Unrestricted Access to `/api/evaluate`
- **Area**: Authentication and authorization (Area B)
- **Risk level**: **HIGH**
- **Exact file or component**: `EvaluationController.java` (lines 11–46), `SecurityConfig.java` (lines 29–33)
- **Evidence**: `SecurityConfig` permits `.anyRequest().authenticated()` for `/api/evaluate`.
- **Actual impact**: Any newly registered user can trigger full 15-benchmark Gemini runs (`POST /api/evaluate`), consuming API quota and compute.
- **Why it matters**: Enables quota exhaustion / denial-of-wallet attacks.
- **Recommended minimal corrective action**: Restrict `/api/evaluate/**` to an admin role (`ROLE_ADMIN`).

### SEC-07 — JWT Accepted via Query String on All Endpoints & Stored in `localStorage`
- **Area**: Authentication and authorization (Area B)
- **Risk level**: **HIGH**
- **Exact file or component**: `JwtAuthFilter.java` (lines 49–53), `App.jsx` (lines 21, 99, 161)
- **Evidence**: `resolveToken` accepts `?token=...` on every endpoint, and `App.jsx` stores the JWT in `localStorage`.
- **Actual impact**: Query-string tokens appear in reverse-proxy/access logs and browser history; `localStorage` tokens are accessible to any XSS payload.
- **Why it matters**: Increases JWT theft surface.
- **Recommended minimal corrective action**: Restrict query-string token acceptance strictly to `/api/projects/*/events` (or exchange for a short-lived single-use SSE ticket), and consider `HttpOnly` cookies for browser sessions.

### SEC-08 — Missing Rate Limiting on `/api/auth/login` and `/api/auth/register`
- **Area**: Authentication and authorization (Area B)
- **Risk level**: **HIGH**
- **Exact file or component**: `AuthController.java` (lines 35–65)
- **Evidence**: No rate limiter, CAPTCHA, or account lockout exists on `/register` or `/login`; `login` also does not null-check `request.username()`/`password()` before `passwordEncoder.matches`.
- **Actual impact**: Brute-force password guessing and automated spam account creation (each getting `100,000` default token quota).
- **Why it matters**: Protects both user accounts and LLM API budget.
- **Recommended minimal corrective action**: Add IP/account rate limiting (e.g., Bucket4j/proxy rate limit) and stricter password/input validation.

### SEC-09 — Deployment Self-Approval & Missing AI Review Verdict Check
- **Area**: Multi-agent pipeline & deployment (Area D / F)
- **Risk level**: **HIGH**
- **Exact file or component**: `PipelineService.java` (lines 260–289)
- **Evidence**: `if (!approved && !project.isReviewApproved())` allows `POST /api/projects/{id}/deploy` with `{"approved": true}` to bypass prior explicit review approval and set `reviewApproved = true` inline. Also, `deploy` checks only that `aiReviewJson` is non-blank, not that `"approved": true`.
- **Actual impact**: Projects with failed AI review (`"approved": false`) can still be marked `DEPLOYED`.
- **Why it matters**: Weakens the human-in-the-loop and AI review gate.
- **Recommended minimal corrective action**: Require explicit prior `reviewApproved` (or separate `/review/approve` endpoint) and verify `aiReviewJson` indicates `approved == true`.

### SEC-10 — Hardcoded `localhost` CORS & Minimal Regex `SecurityScanner`
- **Area**: Configuration & static scanning (Area A / E)
- **Risk level**: **MEDIUM**
- **Exact file or component**: `CorsConfig.java` (lines 11–15), `SecurityScanner.java` (lines 15–26)
- **Evidence**: `CorsConfig` hardcodes `http://localhost:5173` and `http://127.0.0.1:5173`; `SecurityScanner` only checks 5 regex patterns (`CMD_EXEC`, `HARDCODED_SECRET`, `UNSAFE_DESER`, `SCRIPT_ENGINE`, `DOCKER_PRIVILEGED`).
- **Actual impact**: Production domains will be blocked by CORS; `SecurityScanner` misses SQLi, path traversal, XXE, SSRF, and vulnerable dependencies.
- **Why it matters**: CORS blocks production UI; regex scanner gives false confidence if treated as a full SAST tool.
- **Recommended minimal corrective action**: Externalize allowed CORS origins via `VelqonProperties`; document `SecurityScanner` as basic pre-check and pair with SpotBugs/dependency scanning.

## Verified Security Controls (`PASS`)
- **BCrypt password hashing**: `SecurityConfig` configures `BCryptPasswordEncoder`, and `AuthController` hashes passwords before saving (`UserDocument.passwordHash`).
- **Stateless JWT filter**: `SecurityConfig` enforces `SessionCreationPolicy.STATELESS` and requires authentication on `/api/projects/**` and `/api/evaluate/**`.
- **Path traversal & command injection guards**: `ResponseValidator.validateSafeRelativePath` + `SandboxRunner.writeProjectFiles` normalize paths and reject `..` / sandbox escapes; `SandboxRunner.parseAndValidateCommand` restricts executables to `{mvn, npm, gradle}` and rejects shell metacharacters.
- **LLM API key handling**: `GeminiLlmClient` sends the key via `x-goog-api-key` header (not URL) and redacts `apiKey` in exception messages (`sanitizeMessage`).
