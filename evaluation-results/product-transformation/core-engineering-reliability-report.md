# VELQON — Core Engineering Reliability & Production Hardening Report

## 1. Executive Summary
Completed a deep reliability audit and targeted hardening of VELQON's backend orchestration, persistent job ownership, AI provider resilience, sandbox isolation, deployment lifecycle, and quota/rate-limiting controls. Three genuine reliability defects were identified and fixed (`HIGH` duplicate-run quota leak, `MEDIUM` multi-solution final `ProjectStatus` sync, `LOW` duplicate deployment persistence), all `67/67` backend Maven tests and `vite build` (`43` modules) passed, and live end-to-end verification against the rebuilt Docker stack confirmed the fixes.

**Final Verdict**: **PARTIALLY VERIFIED** — Single-node reliability, persistent MongoDB job/project/conversation ownership, atomic IST quota enforcement, fail-closed sandbox execution, and autonomous pipeline delivery are **VERIFIED**; multi-instance `RateLimitFilter` sharing, gVisor/Firecracker kernel isolation, and unconfigured external providers/webhooks remain **NOT VERIFIED / INFRASTRUCTURE-BOUND**.

## 2. Architecture Audit
- **Orchestration & Persistence**: `PipelineService` + `AsyncPipelineService` backed by MongoDB (`projects`, `pipeline_jobs`, `conversations`, `users`, `prompt_logs`). `AsyncPipelineService` uses `@PostConstruct recoverInterruptedJobs()` to mark active jobs `INTERRUPTED` after restarts.
- **Provider Abstraction**: `ModelProviderRegistry` + `AgentRouter` + `GeminiLlmClient` (bounded retries on 429/503 with exponential backoff + jitter) + `ResponseValidator` (safe JSON/path/command validation). Unconfigured providers (`openai`, `deepseek`, `mistral`, `xai`, `openrouter`) are explicitly reported as unconfigured rather than fabricated.
- **Sandbox**: `SandboxRunner` (fail-closed, no local `ProcessBuilder` fallback) -> `velqon-sandbox-proxy-1` (Nginx) -> `velqon-sandbox-1` (`User=sandbox`, `ReadonlyRootfs=true`, `CapDrop=[ALL]`, `PidsLimit=128`, offline Maven `-o`, `toRealPath()` JaCoCo symlink check).

## 3. Defects Discovered
1. **[HIGH] Quota Credit Consumed on Rejected Duplicate Runs (`PipelineController.java`)**: `runAsync` and `runMulti` called `quotaService.consumeExecutionCredit(...)` before checking `AsyncPipelineService` for an already-active job, deducting 1 daily credit even when the duplicate request failed with `400`.
2. **[MEDIUM] Multi-Solution Final `ProjectStatus` Not Updated (`AsyncPipelineService.java`)**: `runMultiSolutionTask` called `selectSolution()` without updating `Project.status` to `DOCS_GENERATED` / `TESTS_FAILED`, leaving completed multi-solution projects in `ANALYZED`.
3. **[LOW] Duplicate Deployment Persistence (`PipelineService.java`)**: Calling `deploy()` repeatedly on an already `DEPLOYED` project appended duplicate `contextStore.saveDeployment(...)` records.
4. **[MEDIUM — Architectural Limitation] Single-Instance `RateLimitFilter` (`RateLimitFilter.java`)**: Uses in-memory `ConcurrentHashMap<String, WindowCounter>`, so rate limits are per-instance rather than shared across multiple backend replicas.
5. **[MEDIUM — Infrastructure Limitation] Host Sandbox Kernel Isolation**: `velqon-sandbox-1` uses standard Docker container hardening (`User=sandbox`, `ReadonlyRootfs=true`, `CapDrop=[ALL]`, `PidsLimit=128`) rather than gVisor/Firecracker.

## 4. Defects Fixed
- Added `AsyncPipelineService.assertNoActiveJob(projectId)` and invoked it before `quotaService.consumeExecutionCredit(...)` in `PipelineController.runAsync` and `PipelineController.runMulti`.
- Updated `AsyncPipelineService.runMultiSolutionTask` to call `pipelineService.markProjectStatus(projectId, ProjectStatus.DOCS_GENERATED)` when a recommended solution exists (or `ProjectStatus.TESTS_FAILED` when partial solutions completed without a clean recommendation).
- Added an idempotency guard in `PipelineService.deploy` (`if (project.getStatus() == ProjectStatus.DEPLOYED) return project;`) plus unit test `PipelineServiceTest.deploy_isIdempotentWhenAlreadyDeployed`.

## 5. Files Changed
- `backend/src/main/java/com/velqon/service/AsyncPipelineService.java`
- `backend/src/main/java/com/velqon/controller/PipelineController.java`
- `backend/src/main/java/com/velqon/service/PipelineService.java`
- `backend/src/test/java/com/velqon/service/PipelineServiceTest.java`

## 6. Test Evidence

| Verification | Type | Status | Evidence |
|---|---|---|---|
| Backend Maven Suite (`mvn clean test -B`) | Unit + Mock/Spring Security | **PASS** | `67/67` passed (`0` failures, `0` errors, `0` skipped), including `PipelineServiceTest` (10), `AsyncPipelineServiceTest` (3), `SecurityAuthorizationTest` (3), `SandboxRunnerTest` (8), `QuotaAndSubscriptionServiceTest` (3), `GeminiLlmClientTest` (7), `ResponseValidatorTest` (13), `ConversationAndDatabaseTest` (3). |
| Frontend Production Build (`vite build`) | Build | **PASS** | `43` modules transformed in `2.57s`. |
| Duplicate Run Quota Guard (Live) | Live Integration | **PASS** | `POST /run-async` -> `JobId=1d2af877-0a6e-43b3-b3fb-8ef43a195d45`; immediate duplicate `POST /run-async` -> `DupRunStatus=400`, `QuotaAfterDup=1/5`. |
| Autonomous Pipeline & Idempotent Deploy (Live) | Live Integration | **PASS** | `JobFinal=READY_FOR_REVIEW`; `Deploy1=DEPLOYED`, `Deploy2=DEPLOYED`. |
| Cross-User Ownership Isolation (Live) | Live Integration | **PASS** | User B accessing User A's job, project status, and ZIP download -> `CrossUserJob=400 CrossUserProj=400 CrossUserZip=400`. |
| Sandbox Hardening Inspection (Live) | Runtime Inspection | **PASS** | `docker inspect velqon-sandbox-1` -> `User=sandbox ReadonlyRootfs=true CapDrop=[ALL] PidsLimit=128`. |
| Multi-Instance Rate Limiting | Architecture Review | **NOT VERIFIED** | Single-instance `ConcurrentHashMap` in `RateLimitFilter.java`. |
| Full 15-Benchmark Gemini Suite | Excluded | **NOT VERIFIED** | Not executed per strict restriction against unapproved full benchmark runs. |

## 7. Security Findings
- **CRITICAL**: None open on the current single-node deployment.
- **HIGH**: Fixed duplicate-run quota leak (`PipelineController.java`).
- **MEDIUM**: `RateLimitFilter` is in-memory per instance; sandbox relies on hardened Linux namespaces/capabilities rather than gVisor/Firecracker.
- **LOW**: Fixed duplicate deployment persistence (`PipelineService.java`).

## 8. Performance and Reliability Limitations
- Gemini free-tier capacity (`503`) can still delay or fail individual requests beyond the bounded 5-attempt exponential backoff.
- Multi-solution runs execute sequentially to avoid concurrent Gemini 503 bursts.

## 9. Remaining Infrastructure Requirements
- Shared Redis/Valkey store for `RateLimitFilter` if scaling horizontally to multiple backend replicas.
- gVisor (`runsc`) or Firecracker runtime on the host for kernel-level untrusted-code isolation.
- Production credentials/webhooks for Stripe/Razorpay billing, external DB inspection (`VELQON_INSPECT_*`), and Git/cloud deployment targets.

## 10. Production Readiness Verdict
**PARTIALLY VERIFIED** — Ready for **controlled single-node beta** with authenticated MongoDB, persistent job/project/conversation ownership, atomic IST quota enforcement, and hardened non-root offline sandbox execution. Horizontal multi-instance rate limiting and kernel-level VM isolation require external infrastructure.
