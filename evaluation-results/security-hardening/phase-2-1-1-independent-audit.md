# VELQON — Phase 2.1.1: Independent Authentication & Authorization Audit

- **Date**: 2026-12-15
- **Audit Mode**: Strict Read-Only Independent Audit
- **Final Verdict**: **`PHASE 2.1 PARTIALLY VERIFIED — REMEDIATION REQUIRED`**

---

## Executive Summary

- **Overall Assessment**: Phase 2.1 fixed the core single-instance IDORs (`findProject`, `listAll`, `getJobStatus`), restricted `/api/evaluate/**` to `ROLE_ADMIN`, removed `?token=` from `JwtAuthFilter`, added `RateLimitFilter`, and updated `frontend/src` to `sessionStorage` + header-authenticated `fetch` SSE/downloads.
- **Confirmed Gaps Requiring Remediation**:
  1. **Job ownership & rate-limit state are in-memory only**: `AsyncPipelineService.jobOwners` (`ConcurrentHashMap`) and `RateLimitFilter.counters` (`ConcurrentHashMap`) are lost on backend restart and are not shared across multiple backend instances.
  2. **Stale running frontend Docker container**: `63c37d88a53e_velqon-frontend-1` (`sha256:467d9d9b...`) still contains `2` `?token=` download URLs in `/app/src/App.jsx` because `frontend` was not rebuilt into a Docker image after the final ZIP-download fix.
- **Phase 2.2 / Production**: Phase 2.2 (`deploy()` approval gate & deployment hardening) can proceed once the stale frontend image is rebuilt when online, while production deployment remains **NOT READY** until persistent/distributed job & rate-limit stores (plus Phase 1 kernel isolation and Phase 2.2/3 fixes) are in place.

---

## Findings Table

| Area | Severity | Status | Evidence |
|---|---|---|---|
| **Job ownership persistence** | **CRITICAL** | **FAIL** *(in-memory only)* | Code inspection: `AsyncPipelineService.java:27` stores `jobOwners` in `ConcurrentHashMap`. Ownership and `jobs` are lost on restart and unavailable to other instances. *(Single-instance live ownership enforcement: PASS in unit tests.)* |
| **Job endpoint IDOR** | **HIGH** | **PASS** *(single-instance)* | `AsyncPipelineService.getJobStatus` (`:90-98`) checks `owner.equals(caller)` and fails closed if missing; `AsyncPipelineServiceTest` verified owner allowed, cross-user/unauth/missing rejected. UUID v4 job IDs prevent enumeration. |
| **SSE authorization** | **HIGH** | **PASS** | `PipelineController.events` (`:124-128`) calls `pipelineService.getStatus(id)` (`findProject`) before subscribing; `JwtAuthFilter` requires `Authorization: Bearer` header. |
| **Project ownership** | **HIGH** | **PASS** | `PipelineService.listAll()` (`:90-98`) scopes to `user.getId()` and returns `List.of()` if missing/unauth; `findProject()` (`:586-604`) rejects `userId == null` or missing user; `PipelineServiceTest` verified. |
| **API authorization coverage** | **HIGH** | **PASS** | `SecurityConfig.java:29-33` permits only `/api/auth/login`, `/api/auth/register`, `/error`, and `OPTIONS`; all `/api/projects/**` require auth; `/api/evaluate/**` requires `hasRole("ADMIN")`. |
| **Evaluation ADMIN restriction** | **HIGH** | **PASS** | `SecurityConfig` + `JwtService` `role` claim + `EvaluationController.validateParams`; `SecurityAuthorizationTest` (`ADMIN` `200`, `STUDENT` `403`, unauth `403`, `k=0` `400`) + live `STUDENT` `403`. |
| **Rate limiting** | **HIGH** | **FAIL (multi-instance)** / **PASS (single-instance)** | `RateLimitFilter.java` enforces per-IP (`auth`) and per-user (`evaluate`, `projects`) limits (`429` + `Retry-After`) in `SecurityAuthorizationTest`. In-memory `ConcurrentHashMap` resets on restart and is not distributed; `getRemoteAddr()` behind a reverse proxy could group users unless forwarded headers are configured. |
| **Frontend token handling** | **HIGH** | **PASS (source)** / **XSS note** | Source `App.jsx` & `CodeExplorer.jsx` use `sessionStorage` (no `localStorage` JWT, `0` `?token=`, `0` console logs, clears on logout/401/403). `sessionStorage` remains JS-accessible (not `HttpOnly` cookie). |
| **Updated frontend Docker image** | **MEDIUM** | **FAIL** | Live `docker exec` on `63c37d88a53e_velqon-frontend-1` (`sha256:467d9d9b...`) showed `sessionStorage` (`4`), `localStorage.getItem('velqon_token')` (`0`), **but `?token=` (`2`)** still present in `/app/src/App.jsx` from the pre-ZIP-fix image. |
| **Phase 1 security regression** | **CRITICAL / HIGH** | **PASS** | `velqon-mongo-1` (`healthy`, `27017` closed), `velqon-sandbox-1` (`healthy`), `velqon-sandbox-proxy-1` (`Up`), `velqon-backend-1` (`Up`), `sandbox-proxy -> sandbox /health` returned `{"status":"UP"}`; `56/56` backend tests passed. |

---

## Endpoint Inventory

| Method | Path | Auth | Role / Ownership | Expensive / Sensitive |
|---|---|---|---|---|
| `POST` | `/api/auth/login`, `/api/auth/register` | `permitAll` | IP rate-limited (`10/60s`) | Credential / account creation |
| `GET` | `/api/auth/me` | Authenticated | Principal `auth.getName()` | User profile |
| `POST` | `/api/evaluate`, `/api/evaluate/csv` | Authenticated | `ROLE_ADMIN` + user rate-limit (`3/60s`) | High (Gemini quota + sandbox) |
| `GET` | `/api/projects` | Authenticated | Scoped to `user.getId()` | Project history |
| `POST` | `/api/projects/**` (create, analyze, generate, tests, debug, docs, review, security-scan, deploy, run-async, run-multi, retry, select) | Authenticated | `findProject(id)` owner check + user rate-limit (`20/60s`) | High (LLM / sandbox / deploy) |
| `GET` | `/api/projects/{id}/status`, `logs`, `events`, `download`, `solutions/{sid}/download` | Authenticated | `findProject(id)` owner check | Project data / SSE / ZIP |
| `GET` | `/api/projects/jobs/{jobId}` | Authenticated | `jobOwners` in-memory owner check | Job status |

---

## Recommended Minimal Remediations

1. **Persist job ownership in MongoDB**: Store `JobStatus` + `ownerUsername` in a `pipeline_jobs` MongoDB collection (with TTL) instead of in-memory `ConcurrentHashMap`.
2. **Rebuild `velqon-frontend` Docker image**: Run `docker compose up -d --build frontend` once online so the running container includes the `fetch`-blob ZIP download without `?token=`.
3. **Distributed rate limiting (for multi-instance)**: Back `RateLimitFilter` with Redis / API gateway rate limiting and configure trusted proxy `ForwardedHeaderFilter` when behind a reverse proxy.
