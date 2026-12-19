# VELQON — Single-Prompt Full-Stack Application Generation & Verification Report

## 1. Executive Summary

This report documents the diagnosis of Gemini `RECITATION`, implementation of provider fallback (`RoutingLlmClient`), upgrade of the full-stack target architecture (Spring Boot 3.4.1 + Spring Data JPA/H2 + React 18/Vite), and live E2E verification.

- **Backend Maven test suite (`mvn clean test -B`)**: **PASS** (`74/74` tests passed, `0` failures, `0` errors, `0` skipped).
- **Frontend production build (`npm run build` / `vite build`)**: **PASS** (`43` modules transformed in `5.75s`, `0` errors).
- **Sandbox Docker build (`velqon-sandbox-1`)**: **PASS** (pre-cached `spring-boot-starter-data-jpa`, `com.h2database:h2`, `react@18.3.1`, `react-dom@18.3.1`, `vite@5.4.11`, `@vitejs/plugin-react@4.3.4`; container status `healthy`).
- **Gemini `RECITATION` diagnosis & `RoutingLlmClient` fallback**: **PASS** (verified root cause via live API diagnostics and unit tests).
- **Live single-prompt full-stack E2E (`GENERATE` → `TESTING` → `PREVIEW_READY` → browser CRUD)**: **BLOCKED** by external LLM provider limits:
  - Primary provider `gemini` (`gemini-3.5-flash-lite`) returned HTTP 200 with empty `parts` (`finishReason=RECITATION, citations=4, safetyRatings=0, promptTokens=933, candidateTokens=0, thoughtsTokens=0`).
  - Configured fallback provider `anthropic` (`claude-sonnet-4-20250514`) was invoked via `RoutingLlmClient` and returned HTTP 400 (`Your credit balance is too low to access the Anthropic API`).
  - Pipeline failed honestly at `ANALYZED` without fabricating files, tests, or preview success.

---

## 2. Gemini `RECITATION` Root-Cause Diagnosis

1. **Observed Payload & Response Metadata**:
   - `GeminiLlmClient` sent a single `generateContent` request with `maxOutputTokens: 8192` and `responseMimeType: "application/json"`.
   - For the `ANALYZE` stage, `gemini-3.5-flash-lite` succeeded and persisted `ANALYZED`.
   - For the `GENERATE` stage on the Task Management Spring Boot prompt, `gemini-3.5-flash-lite` returned HTTP 200 with:
     - `finishReason=RECITATION`
     - `citations=4`
     - `safetyRatings=0`
     - `promptTokens=933`, `candidateTokens=0`, `thoughtsTokens=0`
     - `content.parts=[]`
2. **Root Cause**:
   - The failure is **not** token truncation (`MAX_TOKENS`), **not** safety filtering (`safetyRatings=0`), and **not** response parsing.
   - It originates from `gemini-3.5-flash-lite` model behavior: the model's recitation detector blocks standard Spring Boot CRUD REST controller code generation (`citations=4`).
3. **Fixes Applied in `GeminiLlmClient.java`**:
   - Removed blind temperature escalation and `responseMimeType` toggling on `RECITATION`.
   - Stopped retrying deterministic blocked finish reasons (`RECITATION`, `MAX_TOKENS`, `SAFETY`, `PROHIBITED_CONTENT`, `SPII`, `BLOCKLIST`).
   - Added non-secret candidate diagnostics (`finishReason`, `citations`, `safetyRatings`, `promptTokens`, `candidateTokens`, `thoughtsTokens`) to logs and `IllegalStateException` messages without logging prompts, user data, or API keys.

---

## 3. Provider Fallback & Full-Stack Architecture

1. **Provider Fallback (`RoutingLlmClient.java`)**:
   - Added `@Primary @Component RoutingLlmClient implements LlmClient` delegating to `GeminiLlmClient` and `AnthropicLlmClient`.
   - When the primary provider (`gemini`) fails with an empty/blocked response (`RECITATION`, `empty parts`, `MAX_TOKENS`, `429`, `503`) and `ANTHROPIC_API_KEY` is configured, `RoutingLlmClient` falls back through `LlmClient` to `AnthropicLlmClient`.
   - If the fallback provider is unconfigured or also fails, `RoutingLlmClient` throws a combined diagnostic error and leaves the project ungenerated.
2. **Target Full-Stack Architecture (`Prompts.java`, `PipelineService.java`, `sandbox/`)**:
   - `sandbox/pom.xml` pre-caches `spring-boot-starter-data-jpa` and `com.h2database:h2` for persistent file-backed H2 storage (`jdbc:h2:file:./data/appdb;DB_CLOSE_ON_EXIT=FALSE`) inside the isolated sandbox without exposing external DB credentials.
   - `sandbox/Dockerfile` pre-caches `react@18.3.1`, `react-dom@18.3.1`, `vite@5.4.11`, and `@vitejs/plugin-react@4.3.4` in `/opt/react-cache`.
   - `sandbox/src/SandboxServer.java` builds `frontend/package.json` offline (`npm run build` → `src/main/resources/static/`) before launching `mvn -o -q spring-boot:run`, while preserving `STATIC_WEB`, `NODE_APP`, and `SPRING_BOOT` preview modes.

---

## 4. Verification Matrix

| Check | Status | Evidence |
|---|---|---|
| Backend Maven test suite (`mvn clean test -B`) | **PASS** | `74/74` passed (`GeminiLlmClientTest` 10, `RoutingLlmClientTest` 2, `PromptsTest` 5, `PipelineServiceTest` 11, `SecurityAuthorizationTest` 3, `SandboxRunnerTest` 8, `ResponseValidatorTest` 13, `TargetedDebugHelperTest` 3, `AsyncPipelineServiceTest` 3, `AutonomousEngineTest` 3, `ConversationAndDatabaseTest` 3, `QuotaAndSubscriptionServiceTest` 3, `EvaluationServiceTest` 2, `JwtServiceTest` 2, `SecurityScannerTest` 2, `AgentRouterTest` 1). |
| Frontend production build (`vite build`) | **PASS** | `43` modules transformed in `5.75s`, `0` errors. |
| Sandbox & backend Docker rebuild (`docker compose up -d --build sandbox backend`) | **PASS** | `velqon-sandbox-1` (`healthy`) and `velqon-backend-1` (`Up`). |
| Live `ANALYZING` → `ANALYZED` via `gemini-3.5-flash-lite` | **PASS** | Verified in `single-prompt-fullstack-e2e.mjs` and `/api/projects/{id}/run-async`. |
| Live `RoutingLlmClient` fallback invocation | **PASS** | Backend logs confirmed `Primary provider gemini failed (finishReason=RECITATION, citations=4...); falling back to configured anthropic provider.` |
| Live single-prompt `GENERATE` → `TESTING` → `PREVIEW_READY` → browser CRUD & H2 restart persistence | **BLOCKED** | Primary `gemini-3.5-flash-lite` blocked by `RECITATION` (`citations=4`); fallback `anthropic` rejected with HTTP 400 (`Your credit balance is too low to access the Anthropic API`). |
| `STATIC_WEB`, `NODE_APP`, `SPRING_BOOT` regression & offline React+Vite build in live sandbox | **PARTIAL / NOT VERIFIED** | Code paths preserved in `SandboxServer.java` and dependencies pre-cached in `velqon-sandbox-1`; full-stack React+JPA browser CRUD could not be exercised end-to-end from a single prompt while both configured LLM providers are blocked. |
