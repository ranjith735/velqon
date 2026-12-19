# VELQON — Phase 0: Technical Gap Analysis

- **Date**: 2026-12-15
- **Scope**: End-to-end audit of `velqon/backend`, `velqon/frontend`, MongoDB models, LLM integration, sandbox, and security controls.

## 1. Existing Verified Capabilities (Preserved)

| Component | Current State | Status |
|---|---|---|
| **Java 21 + Spring Boot 3.4.1** | 48 main classes, 57/57 unit & security tests passing | Working |
| **MongoDB Persistence (`--auth`)** | 9 collections (`users`, `projects`, `requirements`, `plans`, `artifacts`, `test_runs`, `prompt_logs`, `deployments`, `pipeline_jobs`) | Working |
| **Auth & Ownership** | JWT (`ROLE_STUDENT`/`ROLE_ADMIN`), BCrypt, `RateLimitFilter`, `findProject` & `pipeline_jobs` ownership | Working |
| **Sandbox Isolation** | `backend -> sandbox-proxy -> sandbox` (`internal: true`, non-root, read-only, `-o` offline, fail-closed) | Working |
| **LLM Integration** | `GeminiLlmClient` (429/503 exponential backoff, `MAX_TOKENS`, key redaction) + `AnthropicLlmClient` | Working |
| **Multi-Solution Async + SSE** | 3-strategy generation (`BALANCED`, `PERFORMANCE`, `MAINTAINABILITY`), `fetch` SSE, ZIP export | Working |

## 2. Technical Gaps vs. Autonomous Platform Vision

1. **No Shared Versioned Execution Context (`PHASE 2`)**:
   - `Project` and `SolutionCandidate` store flat strings (`analysisJson`, `planJson`, `lastTestOutput`) without a versioned `ExecutionContext` tracking parsed requirements, retrieved files, dependencies, decomposed tasks, model decisions, repair history, and final delivery report.
2. **No Project Context Discovery / Retrieval (`PHASE 3`)**:
   - `PipelineService` assumes greenfield generation only. When a project already has files (or follow-up prompts), there is no `ProjectContextRetriever` to scan structure, follow imports/dependencies (`pom.xml`, `package.json`), rank relevant files, and record `filesInspected` transparently.
3. **No Repair Orchestrator & Structured Repair Ledger (`PHASE 4 & 6`)**:
   - Debug retries (`PipelineService.executeSolution`) loop without structured root-cause analysis, `RepairAttemptRecord` history (original error, root cause, files changed, test result), or explicit blocker escalation.
4. **No Model Intelligence (`PHASE 5`)**:
   - `AgentRouter` uses a single bean (`@ConditionalOnProperty`) with no task-complexity assessment, configured-provider inspection, model-selection transparency, or token/cost estimation based on real `usageMetadata`.
5. **No Client-Ready Deliverable Synthesis (`PHASE 7`)**:
   - No structured handoff deliverable summarizing requirements, architecture, models/agents used, files inspected/changed, build/test/repair ledger, security/review findings, and honest limitations/deployment instructions.
6. **UI Monolith (`PHASE 1`)**:
   - `App.jsx` (~700 lines) lacks a dedicated landing view, modular design-system components, retrieved-context inspector, repair-history view, model-telemetry view, and client deliverable report view.
7. **Known Security/Gate Gap**:
   - `PipelineService.deploy(id, approved)` still allows inline `approved=true` without prior `reviewApproved` and does not verify `aiReviewJson.approved == true` (will be tightened alongside Phase 2/6 approval gates).
