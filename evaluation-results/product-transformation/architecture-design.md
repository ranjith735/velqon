# VELQON — Autonomous Platform Architecture Design & Implementation Plan

## 1. Minimal Extension Design (Preserving Existing Architecture)

Rather than introducing new microservices or replacing Spring Boot / MongoDB / React, we extend the existing `Project` / `PipelineService` / `AgentRouter` / `App.jsx` architecture in controlled stages:

### Stage A — Shared Execution Context & Intelligent Context Retrieval (Phases 2 & 3)
- **Model**: Embed `ExecutionContext` inside `Project` (preserving `projects` collection, zero new collections needed):
  - `version`, `originalPrompt`, `parsedRequirements`, `projectStructure`, `retrievedFiles` (`List<RetrievedFileRef>` with path, reason, size), `dependencies`, `tasks` (`List<TaskPlanItem>`), `repairHistory` (`List<RepairAttemptRecord>`), `modelDecisions` (`List<ModelSelectionRecord>`), `deliverable` (`ClientDeliverable`).
- **Service**: `ProjectContextRetriever` (`com.velqon.service`):
  - Inspects existing project `files` (and/or `SolutionCandidate` files), extracts `pom.xml`/`package.json` dependencies, parses Java `package`/`import` references, scores relevance against requirement/error keywords, and records **only actually inspected files** (never claiming full-repo scan if only a subset was read).

### Stage B — Model Intelligence & Multi-Agent Repair Orchestrator (Phases 4, 5, 6, 7)
- **Model Selection (`ModelSelector`)**:
  - Inspects actually configured `LlmClient` / `VelqonProperties` (Gemini / Anthropic, active model, `DEMO_MODE`), selects/annotates model choice per `AgentRole` & task complexity (`ANALYZE`, `GENERATE`, `DEBUG`, `DOCS`, `REVIEW`), records real token usage (`inputTokens`, `outputTokens`, `latencyMs`) and honest cost estimate (only when pricing is known, otherwise `null` / `"N/A"`). Never fakes unavailable providers.
- **Repair Orchestrator (`RepairOrchestrator`)**:
  - Wraps the debug-repair loop: captures real build/test failure output, uses `TargetedDebugHelper` + `ProjectContextRetriever` to locate affected files, records `RepairAttemptRecord` (attempt #, role, original error summary, root cause, files changed, re-test passed/failed, duration), stops at `maxDebugRetries`, and escalates genuine blockers cleanly.
- **Client-Ready Deliverable (`DeliverableBuilder`)**:
  - Compiles real `ClientDeliverable` from `Project` + selected `SolutionCandidate` + `ExecutionContext` (requirement summary, architecture, models/agents actually used, files inspected/created/modified, build/test results, repairs completed, security & AI review findings, limitations, deployment instructions — never claiming deployment occurred unless `ProjectStatus.DEPLOYED`).
- **Approval Gate Hardening**:
  - Ensure `PipelineService.deploy(id, approved)` verifies `aiReviewJson` `"approved": true` (when present) and requires explicit approval + passing tests + passing security scan.

### Stage C — Premium Product UI Redesign (Phase 1)
- Modularize `frontend/src/` into clean, reusable components using a unified dark-first design system (`index.css`):
  - `components/AuthLanding.jsx` (Premium landing + Login/Register)
  - `components/PipelineMonitor.jsx` (Live SSE stage pipeline, agent activity, model selection transparency)
  - `components/ContextAndRepairPanel.jsx` (Retrieved context/files, task decomposition, repair history)
  - `components/DeliverableReport.jsx` (Client-ready deliverable, handoff summary, deployment gate)
  - `CodeExplorer.jsx` & `App.jsx` (Unified IDE-like workspace, responsive sidebar, project history, settings/model info).

### Stage D — End-to-End Verification (Phase 10)
- Backend unit tests (`mvn clean test -B`) for `ProjectContextRetriever`, `ModelSelector`, `RepairOrchestrator`, `DeliverableBuilder`, and `PipelineService` autonomous flow.
- Frontend production build (`vite build`).
- Real harmless end-to-end test through the live Docker stack (respecting Gemini quota) + `evaluation-results/product-transformation/end-to-end-verification.md`.
