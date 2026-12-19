# VELQON — Executive Summary (Production Readiness Audit)

- **Audit Date**: 2026-12-08
- **Audit Scope**: Read-only audit of backend (`Spring Boot 3.4.1`, `Java 21`), frontend (`React 18` + `Vite 5`), Docker/Compose, MongoDB persistence, LLM integration, multi-agent pipeline, sandbox execution, deployment, testing, and scalability.
- **Final Production-Readiness Decision**: **`NOT READY — Critical issues exist.`**

## 1. Overall Production-Readiness Assessment

While VELQON's core AI code-generation, validation, and automated debug loop achieved **80% (`12/15`) `pass@1`** (`92.3%` excluding Gemini `503` capacity failures, `0` generated-test failures after retries) and **47/47** backend unit tests pass, the platform is **not production-ready**. Critical security, isolation, authentication, and deployment gaps prevent safe multi-tenant or internet-facing operation.

## 2. Critical Findings (`4`)

1. **No OS/Container Isolation for Untrusted Code Execution (`SandboxRunner.java`, `backend/Dockerfile`)**:
   - Generated `mvn` / `npm` / `gradle` projects execute directly inside the `backend` container as `root` via `ProcessBuilder`. Stripping `pb.environment()` does not prevent child code from reading `/proc/1/environ`, `/app`, or accessing unauthenticated `mongo:27017` over the Docker network.
2. **Hardcoded Fallback `JWT_SECRET` Used in Docker Compose (`application.yml`, `VelqonProperties.java`, `docker-compose.yml`)**:
   - `application.yml` and `VelqonProperties` default `jwt-secret` to a public static string (`velqon-dev-secret-key-must-be-at-least-32-bytes-long`), and `docker-compose.yml` does not pass `JWT_SECRET` to `backend`. Any attacker can forge valid JWTs for any user.
3. **Credential-Like Key Committed in `.env.example` (`.env.example:4`)**:
   - `.env.example` contains a non-placeholder `ANTHROPIC_API_KEY` value rather than a placeholder string.
4. **Unauthenticated MongoDB Exposed on Host Port `27017` (`docker-compose.yml`)**:
   - `mongo:7` runs without authentication (`MONGO_INITDB_ROOT_USERNAME`/`PASSWORD`) and binds `27017:27017` to the host.

## 3. High-Risk Findings (`8`)

1. **Simulated Deployment Only (`PipelineService.deploy`, `DeploymentDocument`)**: No real Git push, image build/push, target deployment, or rollback is implemented; `deploy()` only writes a summary string to MongoDB.
2. **Deployment Approval Bypass (`PipelineService.deploy:262`)**: Passing `{"approved": true}` in `POST /api/projects/{id}/deploy` self-approves `reviewApproved` on the fly; `deploy()` also never checks whether `aiReviewJson` actually has `"approved": true`.
3. **IDOR & Ownership Bypass Gaps (`AsyncPipelineService.getJobStatus`, `PipelineService.listAll`, `PipelineService.findProject`)**:
   - `GET /api/projects/jobs/{jobId}` has no user ownership check.
   - `listAll()` falls back to `projectRepository.findAll()` if `findUserByUsername` returns empty.
   - `findProject()` skips ownership check if `project.getUserId() == null` or `findUserByUsername` is empty.
4. **Unrestricted Evaluation Endpoint (`EvaluationController`)**: Any authenticated user can invoke `POST /api/evaluate` and burn owner Gemini API quota.
5. **JWT Passed in URL Query Parameter (`JwtAuthFilter`, `App.jsx:161`)**: `token` query parameter is accepted on all endpoints (not restricted to SSE `/events`), risking token leakage in proxy/access logs.
6. **No Auth Rate Limiting or Account Lockout (`AuthController`)**: `/api/auth/login` and `/api/auth/register` have no rate limiting, brute-force protection, or password complexity rules beyond `length >= 6`.
7. **Unbounded Sandbox Disk Growth & Orphaned Subprocesses (`SandboxRunner`)**: `/tmp/velqon-sandbox` is never cleaned up, and `process.destroyForcibly()` on timeout does not kill forked Surefire child JVMs.
8. **Frontend Served via `vite preview` & Hardcoded `localhost` CORS/API (`frontend/Dockerfile`, `CorsConfig.java`)**: `frontend/Dockerfile` uses `vite preview` instead of a production static server (e.g., Nginx), and `CorsConfig` hardcodes `localhost:5173`.

## 4. Medium / Low Findings Summary

- **Medium (`7`)**: Unbounded in-memory `jobs`/`emitters` maps in `AsyncPipelineService`; no MongoDB `@Indexed` or TTL indexes (`PromptLogDocument` grows indefinitely, `Project` embeds all `SolutionCandidate`s toward 16MB BSON limit); `AnthropicLlmClient` lacks retry/backoff and error sanitization; `GeminiLlmClient` lacks a cross-request circuit breaker; `SecurityScanner` is regex-only (5 basic rules) and lacks `mvn` dependency CVE scanning; fixed 4-thread executor with unbounded queue; no Docker `healthcheck` or CPU/memory `deploy.resources` limits.
- **Low (`3`)**: `SseEmitter(0L)` infinite timeout without heartbeats; `EvaluationService` token usage not aggregated in `EvaluationReport`/`results.csv`; SpotBugs plugin configured in `pom.xml` but not wired into build lifecycle (`check` goal).

## 5. Verified vs. Unverified Capabilities

- **Verified (`PASS`)**: Backend Java 21 compilation & 47/47 unit tests; Gemini 429/503 exponential backoff & `MAX_TOKENS` detection; `ResponseValidator` JSON/path/Maven `junit-jupiter` validation; JaCoCo CSV parsing (when `jacoco.csv` exists); SSE multi-solution orchestration (`12/15` full-suite `pass@1`, `0` test failures after retries); `SecurityConfig` stateless JWT enforcement on `/api/projects/**`.
- **Not Verified (`NOT VERIFIED`)**: Live `AnthropicLlmClient` execution; live browser console & responsive UI rendering; SpotBugs static analysis & OWASP/npm CVE scans; multi-user concurrent load/stress behavior.

## 6. Missing Production Features

- Isolated per-execution sandbox containers (network-disabled, non-root, CPU/RAM/PID-capped, ephemeral).
- Real deployment pipeline (Git integration, CI/CD or container registry push, target runtime deploy, rollback, credential vault).
- Secret management (no hardcoded fallback `JWT_SECRET`, authenticated MongoDB, secrets rotation).
- Role-based access control (`ROLE_ADMIN` for `/api/evaluate`), auth rate limiting, and audit/TTL retention.
- Production reverse proxy / TLS termination and Nginx static frontend serving.

## 7. Recommended Priority Order

1. **P0 (Immediate Security)**: Remove hardcoded `JWT_SECRET` fallback and enforce env secret; remove key from `.env.example`; enable MongoDB authentication & remove host `27017` exposure; move `SandboxRunner` execution into isolated ephemeral containers (`--network=none`, non-root, memory/CPU limits).
2. **P1 (Access Control & Integrity)**: Fix IDORs in `getJobStatus`, `listAll`, `findProject`; restrict `/api/evaluate` to admin role; enforce strict two-step `reviewApproved` + `aiReviewJson.approved == true` before `deploy()`; add rate limiting on `/api/auth/**`; restrict query-string JWT to SSE `/events` (or use short-lived SSE ticket).
3. **P2 (Deployment & Persistence)**: Implement real Git/container deployment + rollback (or clearly label as export/dry-run until implemented); add MongoDB indexes + TTL on `prompt_logs`; bound `AsyncPipelineService.jobs` and clean up `/tmp/velqon-sandbox`.
4. **P3 (Production Packaging & Observability)**: Replace `vite preview` with Nginx; externalize CORS origins; add Docker `healthcheck`, CPU/memory limits, Spring Actuator health/metrics, and CI SpotBugs/CVE scanning.
