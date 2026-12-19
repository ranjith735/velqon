# VELQON — Phase 2.1.2: Persistent Job Ownership & Authorization Report

- **Date**: 2026-12-15
- **Verdict**: **`PARTIAL`** *(Implementation and all 57/57 backend unit/security tests pass, including simulated restart/service-reconstruction tests; live `velqon-backend-1` container was intentionally not rebuilt/restarted per safety constraints, so live MongoDB `pipeline_jobs` integration was not exercised at runtime.)*

---

## 1. Root Cause

`AsyncPipelineService.java` previously stored `jobs` and `jobOwners` in in-memory `ConcurrentHashMap` instances (`jobs`, `jobOwners`). On backend restart or across multiple backend replicas, job records and ownership mappings were lost.

---

## 2. Files Changed

- **Created**:
  - `velqon/backend/src/main/java/com/velqon/model/PipelineJobDocument.java`: MongoDB `@Document(collection = "pipeline_jobs")` with `@Id jobId`, `@Indexed projectId`, `@Indexed ownerUsername`, `state`, `message`, `createdAt`, `updatedAt`, and `@Version version`.
  - `velqon/backend/src/main/java/com/velqon/repository/PipelineJobRepository.java`: Spring Data MongoDB repository with `findByJobIdAndOwnerUsername`, `existsByProjectIdAndStateIn`, and `findByStateIn`.
- **Modified**:
  - `velqon/backend/src/main/java/com/velqon/service/AsyncPipelineService.java`: Removed in-memory `jobs` and `jobOwners` maps; persisted job creation, lifecycle transitions, and ownership in MongoDB; added `@PostConstruct recoverInterruptedJobs()`; enforced `pipelineService.getStatus(projectId)` inside `subscribe()` and `enqueue*()`, and `findByJobIdAndOwnerUsername(jobId, caller)` in `getJobStatus(jobId)`.
  - `velqon/backend/src/test/java/com/velqon/service/AsyncPipelineServiceTest.java`: Added tests for persistent ownership, cross-user/unauthenticated rejection, service reconstruction (restart simulation), interrupted-job recovery, null-owner fail-closed, and unauthorized SSE rejection.

---

## 3. MongoDB Persistence & Restart Recovery Design

- **Authoritative Store**: `pipeline_jobs` collection in MongoDB (`PipelineJobDocument` with `@Version` optimistic locking). No in-memory map holds job state or ownership.
- **Duplicate Execution Guard**: `enqueue*()` checks both `jobRepository.existsByProjectIdAndStateIn(projectId, ACTIVE_STATES)` and `activeProjects`.
- **Restart / Recovery Behavior**: `@PostConstruct recoverInterruptedJobs()` queries `findByStateIn(ACTIVE_STATES)` and transitions stale in-flight jobs to `state = "INTERRUPTED"` (`"Job interrupted by backend restart"`). `updateJob()` ignores updates if the persisted job is already in `TERMINAL_STATES` (`MULTI_PIPELINE_COMPLETED`, `READY_FOR_REVIEW`, `COMPLETED_WITH_TEST_FAILURES`, `FAILED`, `INTERRUPTED`), so interrupted jobs are never falsely marked successful.

---

## 4. Ownership Enforcement Coverage

- `POST /api/projects/{id}/run-async`, `run-multi`, `solutions/{sid}/retry`: Require authenticated principal (`requireAuthenticatedUsername()`), verify project ownership (`pipelineService.getStatus(projectId)`), and persist `ownerUsername` from `Authentication.getName()`.
- `GET /api/projects/jobs/{jobId}`: Queries `findByJobIdAndOwnerUsername(jobId, caller)` and double-checks `doc.getOwnerUsername().equals(caller)`, failing closed (`IllegalArgumentException("Job not found: " + jobId)`) on missing, unauthenticated, null-owner, or cross-user requests.
- `GET /api/projects/{id}/events` (SSE): Enforces `pipelineService.getStatus(projectId)` in both `PipelineController.events` and `AsyncPipelineService.subscribe`.

---

## 5. Verification & Data Preservation

- **Backend Test Suite (`mvn clean test -B`)**: **57 / 57** passed (`0` failures, `0` errors, `0` skipped), including `AsyncPipelineServiceTest` (`3/3`), `PipelineServiceTest` (`9/9`), `SecurityAuthorizationTest` (`3/3`), `JwtServiceTest` (`2/2`), `SandboxRunnerTest` (`8/8`).
- **Existing MongoDB Data Preserved** (verified via authenticated `velqon_app` query on `velqon-mongo-1`):
  `projects: 27`, `test_runs: 32`, `artifacts: 26`, `requirements: 27`, `deployments: 3`, `prompt_logs: 86`, `users: 6`, `plans: 16`.
- **Git Status**: All pre-existing uncommitted changes preserved.
- **Remaining Limitation**: Live `velqon-backend-1` container was not rebuilt/restarted in this phase; live MongoDB `pipeline_jobs` read/write should be exercised when `backend` is next rebuilt. Also note `activeProjects` remains an in-JVM fast guard backed by `existsByProjectIdAndStateIn`, while SSE `emitters` remain per-instance connections.
