# VELQON — Critical Backend Audit & Fix Implementation Report

## 1. Executive Summary

This report documents the Phase 1–5 audit, UI regression fix (`project?.status` null dereference), provider availability transparency, security completion, and full regression verification.

- **Backend Maven test suite (`mvn clean test -B`)**: **PASS** (`82/82` tests passed, `0` failures, `0` errors, `0` skipped).
- **Frontend production build (`npm run build` / `vite build`)**: **PASS** (`43` modules transformed in `2.12s` / container build `2.62s`, `0` errors).
- **Docker container stack (`backend`, `frontend`, `sandbox`, `sandbox-proxy`, `mongo`)**: **PASS** (all containers `Up` / `healthy`).
- **Live security & status verification**: **PASS** (`UNAUTH_PREVIEW: 403`, `CROSS_USER_PREVIEW: 400`, `NOT_RUN` / `NOT_SCANNED`, `CREATED` → `FAILED` transition).
- **Browser E2E (`single-prompt-fullstack-e2e.mjs`)**: **PASS for UI/state/error handling** (`CONSOLE_ERRORS: []`, `NETWORK_ERRORS: []`, `Builds: 1`, `Test Results: NOT_RUN`, `Status: FAILED`); **BLOCKED** for full-stack code generation/preview by external LLM provider limits (`gemini-3.5-flash-lite` `RECITATION` + Anthropic insufficient credits).

---

## 2. Phase 1–4 Findings & Fixes

1. **Phase 1 Audit Fix (`ContextStoreService`, `PipelineService`)**:
   - Updated `PipelineService.assertTokenBudgetAvailable(projectId, solutionCount)` to call `ContextStoreService.checkTokenBudgetAvailable(userId, estimated)` so `dailyTokensUsed + dailyTokensReserved + estimated > dailyTokenLimit` is enforced *before* consuming a daily build credit.
2. **Phase 2 Browser E2E Investigation & Fix (`App.jsx`)**:
   - Headless Chrome E2E caught a real UI regression (`TypeError: Cannot read properties of null (reading 'status')`) when `project` was `null` immediately after new-user registration.
   - Fixed `App.jsx` to use optional chaining (`project?.status === 'FAILED_BUDGET'` and `project?.status !== 'FAILED_BUDGET'`), rebuilt `velqon-frontend-1`, and re-verified `CONSOLE_ERRORS: []` and `NETWORK_ERRORS: []`.
3. **Phase 3 Provider Availability Transparency (`RoutingLlmClient.java`, `App.jsx`)**:
   - `RoutingLlmClient` now records `anthropicUnavailableReason` when Anthropic returns a deterministic billing/auth error (`credit balance is too low`, `401`, `403`) so it does not repeatedly hammer an unavailable fallback.
   - `App.jsx` surfaces clear provider-specific explanations when `RECITATION` or `credit balance` errors occur, without exposing API keys or fabricating success.
4. **Phase 4 Security Completion (`ToolCenterController.java`, `SecurityAuthorizationTest.java`)**:
   - Added explicit `NOT_CONFIGURED` entries for `gitleaks` (`Gitleaks Secret Scanner`) and `semgrep` (`Semgrep SAST Scanner`) alongside `cve-scan` (`Dependency CVE Scanner (OWASP / Trivy)`).
   - Verified cross-user JWT rejection (`400`) and unauthenticated rejection (`403`) on `/api/projects/{id}/preview/app/`.

---

## 3. Final Classification Matrix

| Category | Item | Status / Evidence |
|---|---|---|
| **Implemented and verified** | Scoped daily IST token budget, reservations, reconciliation & HTTP 402 | `ContextStoreServiceTest` (`2/2`), `AsyncPipelineServiceBudgetTest` (`2/2`), live `/api/auth/register` (`dailyTokenLimit: 100000`, `tokenBudgetDateIst: '2026-12-19'`). |
| **Implemented and verified** | Explicit statuses (`GENERATING`, `FAILED`, `FAILED_BUDGET`, `FAILED_TESTS`, `NOT_RUN`, `NOT_SCANNED`) | `SecurityScannerTest` (`3/3`), `AsyncPipelineServiceBudgetTest` (`2/2`), live browser E2E (`NOT_RUN`, `FAILED`). |
| **Implemented and verified** | Bounded context injection & stale-artifact clearing | `ProjectContextRetrieverTest` (`1/1`), `PipelineService.generate(...)`. |
| **Implemented and verified** | Model routing precedence & per-stage token limits | `ModelSelectorTest` (`1/1`), `RoutingLlmClientTest` (`2/2`). |
| **Implemented and verified** | Preview endpoint auth (`403` unauth, cross-user block, scoped cookie) & mandatory `JWT_SECRET` & configurable CORS | `SecurityAuthorizationTest` (`4/4`), `JwtServiceTest` (`2/2`), live `UNAUTH_PREVIEW: 403`, `CROSS_USER_PREVIEW: 400`. |
| **Implemented and verified** | Browser UI (`Builds` counter, `NOT_RUN`, `FAILED` transition, `project?.status` null fix, `builds today`, provider error banner) | `vite build` (`43` modules, `2.12s`), `single-prompt-fullstack-e2e.mjs` (`CONSOLE_ERRORS: []`, `NETWORK_ERRORS: []`). |
| **Implemented but not verified** | Offline React 18 + Vite + Spring Data JPA/H2 full-stack preview execution in `velqon-sandbox-1` | Dependencies pre-cached and `SandboxServer.java` offline build implemented; live end-to-end execution not exercised while both configured LLM providers are blocked. |
| **Blocked by external configuration** | Single-prompt full-stack code generation (`GENERATE` → `TESTING` → `PREVIEW_READY` → browser CRUD) | Primary `gemini-3.5-flash-lite` returns `finishReason=RECITATION` (`citations=4`); fallback `anthropic` returns HTTP `400` (`credit balance is too low`). |
| **Blocked by external configuration** | Gitleaks, Semgrep, OWASP Dependency-Check / Trivy | Marked `NOT_CONFIGURED` in `ToolCenterController`; binaries/NVD keys are not installed in containers. |
| **Remaining defects** | None known in application code | All `82/82` backend tests, `vite build`, container health checks, and browser UI smoke checks pass. |
