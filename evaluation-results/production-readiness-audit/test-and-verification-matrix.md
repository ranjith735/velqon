# VELQON — Test & Verification Matrix

| Area / Check | Status | Evidence / Scope | Notes |
|---|---|---|---|
| **Backend Java 21 Compilation** | **PASS** | `mvn clean test -B` compiled 45 main + 11 test files | Verified via Docker `maven:3.9-eclipse-temurin-21` |
| **Backend Unit Tests** | **PASS** | **47 / 47** passed (`0` failures, `0` errors, `0` skipped) | Covers `AgentRouter`, `EvaluationService`, `GeminiLlmClient`, `Prompts`, `ResponseValidator`, `TargetedDebugHelper`, `SandboxRunner`, `JwtService`, `SecurityScanner`, `AsyncPipelineService`, `PipelineService` |
| **Full 15-Benchmark Suite (`k=1`, Gemini)** | **PASS (80%)** | **12 / 15** `pass@1` (`9/15` first-attempt; `12/13` excl. `503`; `0` test failures after retries) | `evaluation-results/final-post-fixes/evaluation-report.json` |
| **Targeted Benchmark 13 & 14 (`k=1`)** | **PASS** | `13-cron-matcher`: `1/1` (3 retries); `14-event-scheduler`: `1/1` (0 retries) | `evaluation-results/targeted-fix-verification/` |
| **JaCoCo Backend Coverage Report** | **PASS** | `jacoco:0.8.12:report` analyzed 58 classes during `mvn clean test -B` | Exact backend % not parsed; generated-project `coveragePercent` was `0.0` in `EvaluationService` (`mvn test` without `jacoco` plugin in generated `pom.xml`) |
| **Docker Compose Stack Health** | **PASS** | `velqon-backend-1` (`:8080`), `velqon-frontend-1` (`:5173`), `velqon-mongo-1` (`:27017`) `Up` | Verified via `docker compose ps` |
| **Frontend Vite Production Build** | **PASS (Build)** | `frontend/Dockerfile` runs `npm run build` (`vite build`) | Built successfully in Docker image |
| **SpotBugs Static Analysis** | **NOT VERIFIED** | `spotbugs-maven-plugin:4.8.6.6` declared in `pom.xml`, not executed | Not wired to `mvn test` lifecycle |
| **Dependency CVE / Vulnerability Scan** | **NOT VERIFIED** | No OWASP Dependency-Check or `npm audit` configured/run | Requires external vulnerability DB / network scan |
| **Live Anthropic Provider** | **NOT VERIFIED** | Active config uses `LLM_PROVIDER=gemini` | `AnthropicLlmClient` inspected statically only (lacks retry/sanitization) |
| **Live Browser Console & Responsive UI** | **NOT VERIFIED** | Not launched in headless browser during read-only audit | `App.jsx` & `CodeExplorer.jsx` inspected statically |
| **Multi-User Load / Concurrency Stress** | **NOT VERIFIED** | Not executed to avoid quota/resource impact | `AsyncPipelineService` uses fixed 4-thread pool + unbounded queue |
| **Production Deployment / Rollback** | **FAIL (Missing)** | `PipelineService.deploy()` only writes a summary string to MongoDB | Real Git/Docker/cloud deployment is not implemented |
| **Sandbox Container Isolation** | **FAIL** | `SandboxRunner` executes untrusted code as `root` in `backend` container | Timeout exists (`120s`), but no OS/network/resource isolation |
