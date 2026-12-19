# VELQON — Phase 2.1: Authentication, Authorization & IDOR Remediation Report

- **Date**: 2026-12-15
- **Scope**: Job IDOR, Project IDOR, `/api/evaluate` authorization, JWT query-parameter exposure, frontend token handling, and rate limiting.

---

## Findings Summary Table

| Finding | Severity | Status | Evidence |
|---|---|---|---|
| **Job IDOR** | **HIGH** | **PASS** | `AsyncPipelineService.java` (`jobOwners` map + `getJobStatus` caller check); `AsyncPipelineServiceTest` verified owner allowed, cross-user/unauth/missing rejected. |
| **Project IDOR** | **HIGH** | **PASS** | `PipelineService.java` (`listAll()` returns `List.of()` when user missing/unauth; `findProject()` rejects `userId == null` or missing user); `PipelineServiceTest` verified cross-user & unowned rejection. |
| **`/api/evaluate` authorization** | **HIGH** | **PASS** | `SecurityConfig.java` requires `hasRole("ADMIN")` on `/api/evaluate/**`; `JwtService` embeds `role` claim; `EvaluationController` validates `k` (`1..5`) & `limit` (`1..15`). Live `STUDENT` request returned `403`; `SecurityAuthorizationTest` verified `ADMIN` `200` / `STUDENT` `403` / unauth `403` / invalid `400`. |
| **JWT query exposure** | **HIGH** | **PASS** | `JwtAuthFilter.resolveToken` accepts `Authorization: Bearer` header only; `App.jsx` & `CodeExplorer.jsx` replaced `?token=` in SSE and ZIP download with `fetch` + `Authorization: Bearer`. Live `?token=` returned `403`; code search returned `0` matches. |
| **Frontend token handling** | **HIGH** | **PASS (with documented XSS limitation)** | `App.jsx` migrated JWT from `localStorage` to `sessionStorage` (cleared on tab close/logout/401/403) and removed all URL token construction; `vite build` succeeded (`1.72s`). *(Note: `sessionStorage` remains JS-accessible; `HttpOnly` cookie auth was deferred to avoid breaking existing Bearer API contracts.)* |
| **Rate limiting** | **HIGH** | **PASS** | `RateLimitFilter.java` enforces per-IP limits on `/api/auth/login` & `/register` (`10/60s`) and per-user limits on `/api/evaluate` (`3/60s`) & `POST /api/projects/**` (`20/60s`), returning `429` + `Retry-After`. Verified by `SecurityAuthorizationTest`. |
| **Phase 1 regression** | **CRITICAL / HIGH** | **PASS** | `mvn clean test -B`: `56/56` passed (including `SandboxRunnerTest` `8/8`, `JwtServiceTest` `2/2`); `velqon-mongo-1` & `velqon-sandbox-1` `healthy`, `velqon-sandbox-proxy-1`, `velqon-backend-1`, `velqon-frontend-1` `Up`; `15` existing `demo-verify` projects preserved. |

---

## 1. Files Changed

- **Backend**:
  - `velqon/backend/src/main/java/com/velqon/config/VelqonProperties.java`: Added `RateLimit` configuration properties.
  - `velqon/backend/src/main/resources/application.yml`: Added `velqon.rate-limit.*` settings.
  - `velqon/backend/src/main/java/com/velqon/security/JwtService.java`: Added `role` claim and `extractRole(String)`.
  - `velqon/backend/src/main/java/com/velqon/security/JwtAuthFilter.java`: Removed `request.getParameter("token")`; maps token `role` to `ROLE_<ROLE>`.
  - `velqon/backend/src/main/java/com/velqon/security/RateLimitFilter.java`: Added configurable per-IP / per-user fixed-window rate limiter (`429` + `Retry-After`).
  - `velqon/backend/src/main/java/com/velqon/security/SecurityConfig.java`: Restricted `/api/evaluate/**` to `hasRole("ADMIN")`, `/api/auth/login` & `/register` `permitAll()`, registered `RateLimitFilter` after `JwtAuthFilter`.
  - `velqon/backend/src/main/java/com/velqon/controller/AuthController.java`: Included `user.getRole()` in JWTs; added null/blank guards on `/login`.
  - `velqon/backend/src/main/java/com/velqon/evaluation/EvaluationController.java`: Added `k` (`1..5`) and `limit` (`1..15`) validation + `400` handler.
  - `velqon/backend/src/main/java/com/velqon/service/AsyncPipelineService.java`: Added `jobOwners` tracking and caller ownership enforcement in `getJobStatus(jobId)`.
  - `velqon/backend/src/main/java/com/velqon/service/PipelineService.java`: Removed `findAll()` fallback in `listAll()` and null-user/unowned bypasses in `findProject()`.
- **Frontend**:
  - `velqon/frontend/src/App.jsx`: Migrated token from `localStorage` to `sessionStorage`; replaced `EventSource(?token=)` with `fetch` `ReadableStream` SSE using `Authorization: Bearer`; replaced ZIP `?token=` link with authenticated `fetch` blob download.
  - `velqon/frontend/src/CodeExplorer.jsx`: Replaced `downloadUrl` anchor with `onDownload` button callback.
- **Tests**:
  - `velqon/backend/src/test/java/com/velqon/security/SecurityAuthorizationTest.java` (new, 3 tests)
  - `velqon/backend/src/test/java/com/velqon/service/AsyncPipelineServiceTest.java` (updated with cross-user/unauth/missing job tests)
  - `velqon/backend/src/test/java/com/velqon/service/PipelineServiceTest.java` (added `findProject_and_listAll_enforceStrictCrossUserOwnership`)

---

## 2. Tests Executed & Live Verification

- **Backend Full Test Suite (`mvn clean test -B`)**: **56 / 56** passed (`0` failures, `0` errors, `0` skipped).
- **Frontend Production Build (`vite build`)**: Passed (`32 modules transformed`, `1.72s`). *(Note: `velqon-frontend-1` container runs the cached image because `node:22-alpine` base image pull failed offline; `vite build` was verified directly against the updated `frontend/src`.)*
- **Live HTTP Verification (`http://localhost:8080`)**:
  - `POST /api/auth/login` (`demo-verify`, `STUDENT`): `200 OK`
  - `GET /api/projects` with `Authorization: Bearer`: `200 OK` (`15` projects)
  - `GET /api/projects?token=<jwt>`: `403 Forbidden`
  - `POST /api/evaluate?k=1` with `STUDENT` Bearer token: `403 Forbidden`
- **Code Search**: `0` occurrences of `getParameter("token")`, `?token=`, or `localStorage.getItem('velqon_token')` / `setItem('velqon_token')`.

---

## 3. Remaining Limitations & API Compatibility

- **API Compatibility**:
  - Clients using `?token=` query parameters for SSE or ZIP downloads must now send `Authorization: Bearer <token>`.
  - `/api/evaluate/**` now requires an account with `role = "ADMIN"` in MongoDB `users` (existing `STUDENT` accounts receive `403`).
- **In-Memory Rate Limiter**: `RateLimitFilter` stores counters in a single-JVM `ConcurrentHashMap`; multi-replica deployments would require Redis or an API-gateway rate limiter.
- **Frontend Token Storage**: `sessionStorage` limits persistence to the browser tab session, but remains readable by JavaScript if an XSS vulnerability occurs (`HttpOnly` cookies would be required for full XSS token isolation).
- **Phase 2.2 / Phase 3 Scope (Untouched)**: `PipelineService.deploy()` self-approval (`approved=true`), simulated deployment/rollback, `vite preview` in `frontend/Dockerfile`, and hardcoded `localhost` CORS remain for subsequent phases.
