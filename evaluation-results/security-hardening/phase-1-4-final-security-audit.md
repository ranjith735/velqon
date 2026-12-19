# VELQON — Phase 1.4: Independent Final Security Audit

- **Date**: 2026-12-14
- **Audit Mode**: Strict Read-Only Audit
- **Final Verdict**: **`REQUIRES EXTERNAL INFRASTRUCTURE`**

---

## Executive Summary

- **Phase 1 (P0) Status**: All actionable Phase 1 / 1.1 / 1.3 security controls are **verified in the running Docker stack** (JWT secret enforcement, `.env.example` cleanup, MongoDB `--auth` & closed host port `27017`, non-root `velqon` backend, dedicated `sandbox` + `sandbox-proxy` + `internal: true` `sandbox_net`, directional network isolation from `backend` and `mongo`, JaCoCo symlink protection, Maven `-o` offline enforcement, and fail-closed `SandboxRunner`).
- **Why `REQUIRES EXTERNAL INFRASTRUCTURE`**: This host runs Docker `runc` without gVisor (`runsc`) or Firecracker; untrusted build processes still share the host Linux kernel (and up to 2 concurrent sandbox runs share UID `999`). Stronger kernel/VM isolation requires deploying on a gVisor/Firecracker-enabled Linux host.
- **Phase 2 Readiness & Remaining Blockers**: Phase 2 (remediation of the original Phase 0 **HIGH** findings) should proceed next, as the Phase 0 HIGH findings (IDORs, `/api/evaluate` authorization, `deploy()` self-approval & simulated deploy, auth rate limiting, `?token=` query exposure, `vite preview`) remain **OPEN** as expected.

---

## Findings Table

| Area | Severity | Status | Evidence |
|---|---|---|---|
| **Sandbox-proxy security** | **HIGH (Remediated)** | **PASS** | `velqon-sandbox-proxy-1` (`nginxinc/nginx-unprivileged:1.27-alpine`, `uid=101`, `ReadOnly=true`, `CapDrop=["ALL"]`, `no-new-privileges:true`, `Ports={}`, `access_log off`). `nginx.conf` uses fixed `proxy_pass http://sandbox:8090` (Host header cannot redirect upstream). *(LOW: `location /` allows any URI; `SandboxServer` returns 404 for unknown paths.)* |
| **Directional network isolation** | **HIGH (Remediated)** | **PASS** | `velqon-backend-1` attached to `app_net` only; `velqon-sandbox-1` attached to `sandbox_net` (`Internal=true`) only. Verified `sandbox` cannot resolve `backend`, `mongo`, or `frontend`, and cannot connect to `172.23.0.5:8080`. `backend -> sandbox-proxy -> sandbox` returned `200`, `passed=true`; `frontend -> backend` (`200`) and `backend -> mongo` (`15` projects) verified. |
| **Sandbox execution isolation** | **CRITICAL (Kernel)** | **REQUIRES EXTERNAL INFRASTRUCTURE** | Container controls verified (`uid=999(sandbox)`, `ReadOnly=true`, `.m2` unwritable, `CapDrop=["ALL"]`, `Mem=1GB`, `NanoCpus=1.0`, `Pids=128`, env cleared, `-o` offline enforced, `toRealPath()` symlink check, `finally` cleanup, fail-closed `SandboxRunner`). However, host uses `runc` (no gVisor/Firecracker). |
| **JWT security** | **CRITICAL (P0)** | **PASS** | `application.yml:36` and `VelqonProperties.java:108` have no dev fallback; `JwtService.validateSecret()` (`@PostConstruct`) rejects blank/placeholder/`<32`-byte secrets; `docker-compose.yml` passes `JWT_SECRET`; zero secrets in logs. |
| **`.env.example` / Secret hygiene** | **CRITICAL (P0)** | **PASS** | `.env.example:4` uses `your-anthropic-api-key-here`; `.env` is ignored by `.gitignore`. *(External rotation of previously exposed key remains a manual action.)* |
| **MongoDB security** | **CRITICAL (P0)** | **PASS** | `mongo:7 --auth` (`healthcheck` healthy), host port `27017` removed (`27017/tcp` internal only), least-privilege `velqon_app` (`readWrite` on `velqon`), unauth queries return `Unauthorized`, all 8 collections preserved. |
| **IDOR & authorization** | **HIGH (Phase 0)** | **FAIL (Open)** | `AsyncPipelineService.getJobStatus` (`PipelineController:130-133`) has no ownership check; `PipelineService.listAll()` (`:90-98`) falls back to `findAll()`; `findProject()` (`:572-584`) skips check if `userId == null`; `EvaluationController` has no `ROLE_ADMIN` guard. |
| **Deployment approval** | **HIGH (Phase 0)** | **FAIL (Open)** | `PipelineService.deploy(id, approved)` (`:262`) allows `approved=true` inline self-approval without prior review and does not check `aiReviewJson.approved == true`. |
| **Rate limiting** | **HIGH (Phase 0)** | **FAIL (Open)** | `AuthController` (`/login`, `/register`) has no rate limiting or brute-force protection. |
| **Token exposure** | **HIGH (Phase 0)** | **FAIL (Open)** | `JwtAuthFilter` (`:49-53`) accepts `?token=` on all endpoints (not just SSE `/events`); `App.jsx` stores JWT in `localStorage`. |
| **Deployment / rollback** | **HIGH (Phase 0)** | **FAIL (Open)** | `PipelineService.deploy()` (`:280-288`) only writes a summary string & `DeploymentDocument` to MongoDB; no real Git/Docker/cloud deploy or rollback exists. |
| **Frontend serving & CORS** | **HIGH (Phase 0)** | **FAIL (Open)** | `frontend/Dockerfile` runs `vite preview`; `CorsConfig` hardcodes `localhost:5173`. |
| **Medium / Low (Phase 0)** | **MEDIUM/LOW** | **FAIL (Open)** | Missing MongoDB `@Indexed` / TTL on `prompt_logs`; unbounded `AsyncPipelineService.jobs`; non-atomic `recordTokenUsage`; `AnthropicLlmClient` lacks retry/sanitization; `SecurityScanner` regex-only. |

---

## Infrastructure Limitation

- **Container Runtime**: `docker info` confirms `runc` (`io.containerd.runc.v2`) and `nvidia`; **neither gVisor (`runsc`) nor Firecracker/Kata is installed**.
- **Shared Kernel & UID**: All containers share the host Linux kernel, and up to 2 concurrent sandbox executions share UID `999` (`sandbox`) inside `velqon-sandbox-1` (separated by UUID directories and `Semaphore(2)`).
- **Conclusion**: Stronger multi-tenant kernel/VM isolation requires external Linux infrastructure with `runsc` (gVisor) or Firecracker/Kata.

---

## Test Evidence Summary

- **`SandboxServerTest`**: **8 / 8** passed (valid CSV, missing CSV, symlink escape, symlink parent dir escape, non-regular file, `-o` enforcement, bypass rejection, unsupported command rejection).
- **Backend Unit Tests**: **52 / 52** passed in full suite (`mvn clean test -B`); **18 / 18** re-verified in `SandboxRunnerTest`, `PipelineServiceTest`, `JwtServiceTest`.
- **Runtime Connectivity & Security**:
  - `velqon-sandbox-1 -> backend:8080` (DNS & IP `172.23.0.5:8080`), `mongo:27017`, `frontend:5173`: all blocked.
  - `backend -> sandbox-proxy -> sandbox`: `IsolationVerifyTest` passed (`STATUS=200`, `passed=true`, `exitCode=0`), `/health` returned `{"status":"UP"}`, unauth `/execute` returned `401`.
  - `frontend` (`http://localhost:5173`): `HTTP 200`; `backend -> mongo`: `GET /api/projects` returned `15` projects.
- **Not Executed**: Full 15-benchmark Gemini suite (intentionally skipped to preserve quota), live `AnthropicLlmClient`, SpotBugs/CVE scans.
