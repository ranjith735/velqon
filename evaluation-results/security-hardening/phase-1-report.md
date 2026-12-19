# VELQON — Phase 1: Critical Security Fixes (P0) Report

- **Date**: 2026-12-08
- **Scope**: 4 CRITICAL security vulnerabilities from the production-readiness audit.
- **Preservation**: All existing Spring Boot / Java 21 / React + Vite architecture, REST contracts, Gemini config (`gemini-3.5-flash-lite`, `DEMO_MODE=false`), benchmark JSONs, historical reports, and `mongo_data` volume preserved.

---

## Summary Status Table

| # | Critical Issue | Status | Notes |
|---|---|---|---|
| 1 | Sandbox isolation (`SandboxRunner`) | **REQUIRES MANUAL ACTION** | Non-root user (`velqon`), cleared child env, JVM caps, process-tree kill, and workspace cleanup implemented & verified; ephemeral container-per-run & `--network=none` isolation requires an external orchestrator (cannot be done inside `backend` without forbidden Docker socket / `--privileged`) |
| 2 | Hardcoded fallback `JWT_SECRET` | **FIXED AND VERIFIED** | Fallback removed; `@PostConstruct` fails fast when missing/placeholder/`<32` bytes; Compose passes `JWT_SECRET` |
| 3 | Credential-like key in `.env.example` | **FIXED AND VERIFIED** | Replaced with placeholder; `.env` verified gitignored; manual key rotation recommended |
| 4 | Unauthenticated MongoDB & host port `27017` | **FIXED AND VERIFIED** | `--auth` enabled, `velqon_root` + least-privilege `velqon_app` created non-destructively, host port `27017` removed, all 8 collections preserved |

---

## 1. Fix 1 — Sandbox Isolation (`REQUIRES MANUAL ACTION` for Full Container Isolation)

- **Original Cause**: `SandboxRunner.java` spawned `ProcessBuilder` directly inside `velqon-backend-1` running as `root` (`backend/Dockerfile` had no `USER`), inheriting environment variables (except 4 removed keys) and sharing the container's filesystem and network (`mongo:27017`).
- **Files Modified**:
  - `velqon/backend/Dockerfile`
  - `velqon/backend/src/main/java/com/velqon/sandbox/SandboxRunner.java`
  - `velqon/backend/src/main/java/com/velqon/service/PipelineService.java`
  - `velqon/backend/src/main/java/com/velqon/evaluation/EvaluationService.java`
  - `velqon/backend/src/test/java/com/velqon/sandbox/SandboxRunnerTest.java`
- **Minimal Implementation & Controls**:
  - Added non-root `velqon` user (`uid=999`) in `backend/Dockerfile` with `/home/velqon/.m2` and `/tmp/velqon-sandbox` owned by `velqon`.
  - Replaced selective key removal with `configureMinimalEnvironment()` (`env.clear()`, retaining only `PATH`, `HOME`, `JAVA_HOME`, `MAVEN_HOME`, and `MAVEN_OPTS=-Xmx512m -XX:ActiveProcessorCount=1`).
  - Added `destroyProcessTree()` using `Process.descendants()` on timeout.
  - Added `cleanupProjectDir()` called after JaCoCo coverage reads in `PipelineService` and `EvaluationService`.
  - Docker socket is **not** mounted and `--privileged` is **not** used.
- **Verification**:
  - `docker exec velqon-backend-1 id` -> `uid=999(velqon) gid=999(velqon) groups=999(velqon)`.
  - `SandboxRunnerTest` (`6/6` passed): verified minimal env stripping, workspace cleanup, path escape rejection, and command-injection rejection.
- **Remaining Risks / Architectural Limitation**:
  - Because `velqon-backend-1` cannot spawn separate ephemeral Docker containers without mounting `/var/run/docker.sock` or using `--privileged` (both explicitly forbidden), generated Maven/test processes still execute inside `velqon-backend-1`'s network/PID/filesystem namespace (`--network=none` and `--read-only` rootfs per build are not active).
  - **Manual Action Required**: For production multi-tenant untrusted code execution, integrate an external sandbox orchestrator (e.g., Kubernetes ephemeral `Job` pods with `networkPolicy: deny-all`, `readOnlyRootFilesystem: true`, `runAsNonRoot: true`, or Firecracker/gVisor).

---

## 2. Fix 2 — JWT Secret Configuration (`FIXED AND VERIFIED`)

- **Original Cause**: `application.yml` and `VelqonProperties.java` defaulted `jwt-secret` to a public development string, and `docker-compose.yml` did not pass `JWT_SECRET` to `backend`.
- **Files Modified**:
  - `velqon/backend/src/main/resources/application.yml`
  - `velqon/backend/src/main/java/com/velqon/config/VelqonProperties.java`
  - `velqon/backend/src/main/java/com/velqon/security/JwtService.java`
  - `velqon/docker-compose.yml`
  - `velqon/backend/src/test/java/com/velqon/security/JwtServiceTest.java`
- **Security Controls**:
  - Removed hardcoded fallback in `application.yml` (`${JWT_SECRET:}`) and `VelqonProperties.java` (`""`).
  - Added `@PostConstruct validateSecret()` in `JwtService` rejecting null/blank, placeholder prefixes (`change-this`, `your-`, `velqon-dev`), or `< 32` UTF-8 bytes.
  - Passed `JWT_SECRET: ${JWT_SECRET}` to `backend` in `docker-compose.yml`.
- **Verification**:
  - `JwtServiceTest` (`2/2` passed) verified valid round-trip and rejection of empty/short/placeholder secrets.
  - `docker run --rm -e JWT_SECRET="" velqon-backend --server.port=0` failed startup immediately with `IllegalStateException: JWT_SECRET must be configured via environment with at least 32 bytes (256 bits) and must not use a placeholder.`
  - Live `velqon-backend-1` started cleanly with `.env`'s 45-char `JWT_SECRET`; `POST /api/auth/login`, `GET /api/auth/me`, and `GET /api/projects` succeeded; no secret appeared in `docker logs`.

---

## 3. Fix 3 — Credential-Like API Key in `.env.example` (`FIXED AND VERIFIED`)

- **Original Cause**: `velqon/.env.example` line 4 contained a non-placeholder `ANTHROPIC_API_KEY` value.
- **Files Modified**:
  - `velqon/.env.example`
- **Security Controls**:
  - Replaced line 4 with `ANTHROPIC_API_KEY=your-anthropic-api-key-here` and added placeholder MongoDB credential variables (`MONGO_ROOT_USERNAME`, `MONGO_ROOT_PASSWORD`, `MONGO_APP_USERNAME`, `MONGO_APP_PASSWORD`, `MONGODB_URI`).
  - Verified `.gitignore` ignores `.env` (`git check-ignore -v .env` -> `.gitignore:1:.env .env`).
  - Scanned workspace files for `sk-ant-`, `AIza...`, `AQ.Ab`, and `PRIVATE KEY`; only `SecurityScanner` regex definitions/tests matched.
- **Manual Action Recommended**: Revoke and rotate the previously committed Anthropic API key value externally (no external revocation or Git history rewrite was performed).

---

## 4. Fix 4 — MongoDB Authentication & Network Exposure (`FIXED AND VERIFIED`)

- **Original Cause**: `mongo:7` in `docker-compose.yml` ran without `--auth` and exposed `"27017:27017"` on the host.
- **Files Modified**:
  - `velqon/docker-compose.yml`
  - `velqon/.env` (local only, gitignored; added `MONGO_ROOT_USERNAME`, `MONGO_ROOT_PASSWORD`, `MONGO_APP_USERNAME`, `MONGO_APP_PASSWORD`, updated `MONGODB_URI` with `velqon_app` credentials)
- **Migration & Controls**:
  - Created backup via `mongodump --db velqon --out /tmp/velqon-backup` before enabling auth.
  - Created `velqon_root` (`root` on `admin`) and least-privilege `velqon_app` (`readWrite` on `velqon`).
  - Enabled `command: ["--auth"]` and `healthcheck` on `mongo`, removed `ports: - "27017:27017"`, and configured `backend` `depends_on: mongo: condition: service_healthy`.
- **Verification & Data-Preservation Evidence**:
  - `docker compose ps`: `velqon-mongo-1` is `Up (healthy)` with `27017/tcp` (not published on host); `velqon-backend-1` and `velqon-frontend-1` are `Up`.
  - Unauthenticated query inside `velqon-mongo-1` failed with `UNAUTH_BLOCKED:Unauthorized`.
  - Authenticated `velqon_app` query succeeded and confirmed all 8 collections preserved: `projects: 26`, `test_runs: 23`, `artifacts: 23`, `requirements: 26`, `deployments: 3`, `prompt_logs: 70`, `users: 5`, `plans: 15`.
  - Backend connected as `userName='velqon_app', source='velqon'` and `GET /api/projects` returned `15` existing projects for `demo-verify`.

---

## 5. Regression & Unverified Items

- **Backend Unit Tests (`mvn clean test -B`)**: **50 / 50** passed (`0` failures, `0` errors, `0` skipped).
- **Not Verified in Phase 1**: Live Gemini pipeline run in the hardened container (skipped intentionally to avoid consuming API quota), live `AnthropicLlmClient`, and Phase 2 HIGH/MEDIUM findings (`deploy()`, IDORs, rate limiting, Nginx frontend, etc.).
