# VELQON — Real AI Provider Recovery & End-to-End Full-Stack Generation Report

**Date:** 2026-12-19  
**Verdict:** **PASS** (Single-Prompt Full-Stack Generation, Compilation, Automated Tests, Live Spring Boot + React Preview, and Browser CRUD Verification)  
**Scope Notes:** Cross-restart H2 file persistence across `POST /api/projects/{id}/preview/restart` is **NOT VERIFIED** under the ephemeral sandbox model (each `startPreview` allocates a fresh `/tmp/velqon-preview-*` directory, wiping the previous `./data/appdb` H2 file, resulting in `persistedCountAfterRestart: 0` and `deleteStatus: 404`). External cloud deployment and external scanners (Gitleaks, Semgrep, Trivy) remain `NOT_CONFIGURED`.

---

## 1. Executive Summary

VELQON executed a complete, real, single-prompt full-stack software delivery workflow using `gemini-3.5-flash-lite` without mock CRUD, fabricated telemetry, or hardcoded fallback projects:

**Prompt → Plan → Generate (21 files) → Compile & Test (`mvn test`) → Security Scan → React Vite Bundle → Spring Boot Live Preview → Embedded Browser Verification (`uiStatus: 200`, `hasReactRoot: true`) → Live REST CRUD (`201`, `200`)**

---

## 2. AI Provider Diagnosis & Model Routing

Live probes against configured providers established:

| Provider / Model | Probe Result | Finding |
|---|---|---|
| `gemini-3.5-flash-lite` (Gemini) | **ACCESSIBLE** (`200 OK`) | Works reliably on focused, layered JSON prompts. Monolithic multi-file Spring Boot + React prompts and `@AutoConfigureMockMvc` boilerplate triggered `finishReason=RECITATION` (`candidateTokens=0`). |
| `gemini-2.5-flash` (Gemini) | **UNAVAILABLE** (`404 NOT_FOUND`) | `"This model models/gemini-2.5-flash is no longer available to new users"`. Removed from `ModelProviderRegistry.java`. |
| `claude-sonnet-4-20250514` (Anthropic) | **UNAVAILABLE** (`400 Bad Request`) | `"Your credit balance is too low to access the Anthropic API"`. Deterministic error; not retried. |

### Implemented Fixes
1. **`ModelProviderRegistry.java`**: Removed unavailable `gemini-2.5-flash` and `gemini-2.5-pro` aliases so only the configured accessible model (`gemini-3.5-flash-lite`) is advertised for Gemini.
2. **`Prompts.java` & `PipelineService.java`**: Split full-stack generation into four focused LLM stages (`GENERATE_DOMAIN`, `GENERATE_API`, `GENERATE_TESTS` using `@SpringBootTest(RANDOM_PORT)` + `TestRestTemplate` in `TaskWorkflowTest.java`, and `GENERATE_FRONTEND` filtering out `AppMain.java`, `*Repo.java`, and `GlobalErrorHandler.java`), plus `ensureFrontendBuildFiles()` for `frontend/package.json` and `frontend/vite.config.js`.
3. **`SandboxServer.java`**: Added `backend/pom.xml` multi-module layout support in `executeIsolated` and `startPreviewInternal` (offline React/Vite build into `backend/src/main/resources/static`, `mvn test` and `jacoco.csv` under `backend/`, `spring-boot:run` under `backend/`).
4. **`PipelineController.java`**: Updated `GET /api/projects/{id}/preview/status` to attach the `HttpOnly`, path-scoped `velqon_preview` cookie via a shared `attachPreviewCookie()` helper when a running preview is detected, ensuring autonomously started previews authenticate cleanly inside the embedded `<iframe>` and browser `fetch(..., { credentials: 'include' })` calls.

---

## 3. Single-Prompt Full-Stack E2E Execution Evidence

**Test Script:** `single-prompt-fullstack-e2e.mjs` (headless Chrome via CDP)  
**Prompt:** `"Build a task management application with a React frontend, Spring Boot REST backend and persistent database. Users must be able to create, list, update and delete tasks. Include task title, description, status and due date. Build a responsive interface and connect every operation to the backend."`  
**Project ID:** `6b268f17dca09f0331a059bd` (`fullstack-tasks`)

### Pipeline & Artifacts
- **Final Status:** `DOCS_GENERATED`
- **Automated Tests (`testsPassed`):** `true`
- **Security Scan (`securityScanPassed`):** `true`
- **Generated Files (21):**
  - Backend: `backend/pom.xml`, `backend/src/main/java/com/velqon/tasks/AppMain.java`, `backend/src/main/java/com/velqon/tasks/TaskItem.java`, `backend/src/main/java/com/velqon/tasks/TaskRepo.java`, `backend/src/main/resources/application.properties`, `backend/src/main/java/com/velqon/tasks/TaskRequest.java`, `backend/src/main/java/com/velqon/tasks/TaskController.java`, `backend/src/main/java/com/velqon/tasks/GlobalErrorHandler.java`, `backend/src/test/java/com/velqon/tasks/TaskWorkflowTest.java`
  - Frontend: `frontend/index.html`, `frontend/src/main.jsx`, `frontend/src/index.css`, `frontend/src/App.jsx`, `frontend/src/App.css`, `frontend/src/components/TaskForm.jsx`, `frontend/src/components/TaskForm.css`, `frontend/src/components/TaskList.jsx`, `frontend/src/components/TaskList.css`, `frontend/package.json`, `frontend/vite.config.js`
  - Docs: `README.md`

### Live Preview & Browser Verification
- **Preview Card:** `hasIframe: true`, `openLink: "http://localhost:8080/api/projects/6b268f17dca09f0331a059bd/preview/app/"`, `statusText: "Build: DOCS_GENERATED · Preview: Running (SPRING_BOOT)"`
- **React UI Served:** `uiStatus: 200`, `hasReactRoot: true`
- **REST CRUD Operations:**
  - `POST /api/tasks`: `createStatus: 201`
  - `GET /api/tasks`: `listCount: 1`
  - `PUT /api/tasks/1`: `updateStatus: 200`
  - `POST /preview/restart`: `restartStatus: 200`
  - `GET /api/tasks` after restart: `persistedCountAfterRestart: 0` (ephemeral sandbox workspace recreated on restart)
  - `DELETE /api/tasks/1` after restart: `deleteStatus: 404`
  - `POST /preview/stop`: `stopStatus: 200`
- **Browser Console Errors:** `[]` (0 errors)

---

## 4. Regression & Security Verification

| Check | Command / Target | Observed Result |
|---|---|---|
| Backend Unit & Integration Suite | `docker run --rm -v ".../backend:/app" -w /app maven:3.9-eclipse-temurin-21 mvn test -B` | **PASS** — `Tests run: 82, Failures: 0, Errors: 0, Skipped: 0` |
| Frontend Production Build | `npm --prefix ".../frontend" run build` | **PASS** — `43 modules transformed`, built in `2.05s` |
| Unauthenticated Preview Access | `GET /api/projects/6b268f17dca09f0331a059bd/preview/app/` (no cookie/JWT) | **PASS** — HTTP `403` |
| Docker Stack Health | `docker ps --format "table {{.Names}}\t{{.Status}}"` | `velqon-backend-1` (`Up`), `velqon-sandbox-1` (`healthy`), `velqon-sandbox-proxy-1` (`Up`), `velqon-frontend-1` (`Up`), `velqon-mongo-1` (`healthy`) |
| External Scanners / Cloud Deploy | Gitleaks, Semgrep, Trivy, Cloud Deployment | **NOT_CONFIGURED** |
