# VELQON — Persistent Workspace & Database Across Preview Restarts Report

**Date:** 2026-12-19  
**Verdict:** **PASS**  
*(Data and generated source files survive preview stop/start, preview restart, and `velqon-sandbox-1` + `velqon-backend-1` container restarts. Host/machine-level disk failure recovery was not tested.)*

---

## 1. Root Cause

Two defects caused generated source files and H2 database records to disappear on `preview/stop` and `preview/restart`:
1. **`SandboxServer.java` (`stopPreviewInternal`)**: Called `cleanupDir(existing.workDir)` on every preview stop and at the start of every `startPreviewInternal`, deleting `previews/<projectId>` (both generated source files and `backend/data/appdb.mv.db`).
2. **`docker-compose.yml` (`sandbox` service)**: Mounted `/tmp/velqon-sandbox` as an in-memory `tmpfs` with no persistent Docker volume, so any `sandbox` container restart wiped all preview workspaces.

---

## 2. Workspace Architecture — Before vs. After

| Aspect | Before | After |
|---|---|---|
| Preview Workspace Path | `/tmp/velqon-sandbox/previews/<projectId>` (`tmpfs`) | `/var/velqon/workspaces/<projectId>` (named volume `sandbox_workspaces`) |
| `preview/stop` Behavior | Killed process tree + deleted `workDir` | Gracefully stops process tree (`SIGTERM` -> `waitFor(5s)` -> `SIGKILL`) and **preserves** `workDir` and `backend/data/` |
| `preview/restart` / `start` | Deleted `workDir` before relaunch | Stops existing process tree, updates source files in place (preserving `backend/data/appdb.mv.db`), rebuilds/relaunches from same workspace |
| Ephemeral `/execute` Tests | `/tmp/velqon-sandbox/exec-*` (`tmpfs`, cleaned up) | Unchanged (`/tmp/velqon-sandbox/exec-*`, cleaned up) |
| Explicit Project Delete | No `DELETE /api/projects/{id}` endpoint | `DELETE /api/projects/{id}` validates ownership, stops preview, deletes `/var/velqon/workspaces/<projectId>` via `POST /workspace/delete`, revokes grants, and deletes MongoDB record |
| Sandbox Restrictions | Non-root `sandbox`, `read_only: true`, `cap_drop: [ALL]`, `no-new-privileges`, `sandbox_net` (`internal: true`) | All restrictions preserved; symlink target rejection added in `writeValidatedFiles()` |

---

## 3. Database Persistence Implementation

- Generated Spring Boot applications configure file-backed H2 in `backend/src/main/resources/application.properties`:
  `spring.datasource.url=jdbc:h2:file:./data/appdb;DB_CLOSE_ON_EXIT=FALSE`
- `SandboxServer` launches `mvn -o -q spring-boot:run` with working directory `/var/velqon/workspaces/<projectId>/backend`, persisting H2 state to `/var/velqon/workspaces/<projectId>/backend/data/appdb.mv.db` on the `velqon_sandbox_workspaces` Docker volume.
- `destroyProcessTree()` sends `SIGTERM` (`ProcessHandle::destroy` / `process.destroy()`) and waits up to 5 seconds before falling back to `SIGKILL` (`destroyForcibly`), allowing Spring Boot / H2 to flush and release database file locks cleanly on stop and restart.

---

## 4. Files Changed

- [docker-compose.yml](file:///c:/Users/RANJITH/OneDrive/Desktop/velqon/velqon/docker-compose.yml): Added `sandbox_workspaces` named volume mounted at `/var/velqon/workspaces` and `SANDBOX_WORKSPACES_ROOT=/var/velqon/workspaces` on `sandbox`.
- [sandbox/Dockerfile](file:///c:/Users/RANJITH/OneDrive/Desktop/velqon/velqon/sandbox/Dockerfile): Created `/var/velqon/workspaces` owned by `sandbox:sandbox`.
- [SandboxServer.java](file:///c:/Users/RANJITH/OneDrive/Desktop/velqon/velqon/sandbox/src/SandboxServer.java): Added `workspacesRoot`, `/workspace/delete` endpoint, non-destructive `stopPreviewInternal`, graceful `destroyProcessTree`, symlink rejection in `writeValidatedFiles`, and reuse of existing workspace files when `files` is empty.
- [SandboxRunner.java](file:///c:/Users/RANJITH/OneDrive/Desktop/velqon/velqon/backend/src/main/java/com/velqon/sandbox/SandboxRunner.java): Added `deleteWorkspace(String projectId)` via shared `postProjectControl()`.
- [PipelineService.java](file:///c:/Users/RANJITH/OneDrive/Desktop/velqon/velqon/backend/src/main/java/com/velqon/service/PipelineService.java): Added `deleteProject(String projectId)`.
- [PipelineController.java](file:///c:/Users/RANJITH/OneDrive/Desktop/velqon/velqon/backend/src/main/java/com/velqon/controller/PipelineController.java): Added `@DeleteMapping("/{id}")` clearing `velqon_preview` cookie and revoking preview grants.
- [SandboxRunnerTest.java](file:///c:/Users/RANJITH/OneDrive/Desktop/velqon/velqon/backend/src/test/java/com/velqon/sandbox/SandboxRunnerTest.java): Added `deleteWorkspace_sendsAuthenticatedDeleteRequest` and `deleteWorkspace_rejectsTraversalProjectId`.
- `single-prompt-fullstack-e2e.mjs` (scratch E2E script): Extended to execute the complete 14-step persistence sequence.

---

## 5. 14-Step Persistence E2E Evidence (`single-prompt-fullstack-e2e.mjs`)

**Project ID:** `6b2692cd2764045a8f8b3a08` (`fullstack-tasks`)  
**Pipeline Result:** `DOCS_GENERATED`, `testsPassed: true`, `securityScanPassed: true`, `18` generated files (`backend/`, `frontend/`, `README.md`), `PREVIEW_CARD`: `hasIframe: true` (`Running (SPRING_BOOT)`).

| Step | Action | Observed Result |
|---|---|---|
| 1–3 | Generate, verify `backend/` + `frontend/` + `README.md`, launch preview | `uiStatus: 200`, `hasReactRoot: true`, `18` files |
| 4–5 | Create task `Persistence Test` & read back | `createStatus: 201`, `listCountInitial: 1` |
| 6 | Stop preview (`POST /preview/stop`) | `stop1Status: 200`, `runningWhileStopped: false` |
| 7–9 | Start preview again, verify files & `Persistence Test` task | `start2Status: 200`, `fileCountAfterStart: 18`, `persistedAfterStopStart: true` |
| 10 | Update task (`Persistence Test Updated`, `status: DONE`) | `updateStatus: 200` |
| 11–12 | Restart preview (`POST /preview/restart`) & verify updated task | `restartStatus: 200`, `persistedAfterRestart: true` |
| 13–14 | Delete task & verify empty list, then stop preview | `deleteStatus: 204`, `countAfterDelete: 0`, `finalStopStatus: 200` |
| Console / Network | Headless Chrome CDP logs | `CONSOLE_ERRORS: []`, `NETWORK_ERRORS: []` |

---

## 6. Cross-Project Isolation, Process Cleanup & Container Restarts

- **Stale Process Check (`docker exec velqon-sandbox-1 ps aux`)**: After `finalStopStatus: 200`, only `PID 1 (SandboxServer)` remained running; zero `mvn` or `spring-boot` processes remained.
- **Unauthenticated Preview Access**: `GET /api/projects/6b2692cd2764045a8f8b3a08/preview/app/` returned HTTP `403`.
- **Cross-User Isolation**: Registered a separate user (`iso_*@velqon.local`) and tested against `6b2692cd2764045a8f8b3a08`:
  - `GET /status`: `400`
  - `POST /preview/start`: `400`
  - `GET /preview/app/`: `400`
  - `DELETE /api/projects/{id}`: `400`
- **Owner Project Deletion**: Created `6b2694ed2764045a8f8b3a1a` as its owner, called `DELETE /api/projects/6b2694ed2764045a8f8b3a1a` (`200`), and verified `GET /status` returned `400`.
- **Container Restart Durability (`docker restart velqon-sandbox-1 velqon-sandbox-proxy-1 velqon-backend-1`)**:
  - All three containers returned healthy/running (`velqon-sandbox-1` healthy).
  - Verified `/var/velqon/workspaces/6b2692cd2764045a8f8b3a08/frontend/src/App.jsx` (`3151` bytes), `README.md` (`643` bytes), and `backend/data/appdb.mv.db` (`28672` bytes) survived intact across both `sandbox` and `backend` container restarts.

---

## 7. Regression Suites

- **Backend Maven Tests (`mvn test -B` in `maven:3.9-eclipse-temurin-21`)**: **PASS** — `Tests run: 84, Failures: 0, Errors: 0, Skipped: 0`.
- **Frontend Production Build (`npm run build`)**: **PASS** — `43 modules transformed`, built in `1.29s`.
- **Docker Compose Stack**: `velqon-sandbox-1` (`healthy`), `velqon-backend-1` (`Up`), `velqon-sandbox-proxy-1` (`Up`), `velqon-frontend-1` (`Up`), `velqon-mongo-1` (`healthy`).

---

## 8. Remaining Limitations

- Host/machine-level crash or disk failure recovery was not tested.
- If a project uses an external database (PostgreSQL/MySQL) rather than embedded H2, that external database remains out of scope of the sandbox volume.
