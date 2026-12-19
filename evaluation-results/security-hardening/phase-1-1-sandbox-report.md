# VELQON — Phase 1.1: Genuine Sandbox Isolation Report

- **Date**: 2026-12-14
- **Final Security Status**: **`REQUIRES EXTERNAL INFRASTRUCTURE`**

*(Note: Container-level isolation, `internal: true` network blocking, non-root execution, read-only rootfs, resource limits, and fail-closed backend integration are implemented and verified. Status is `REQUIRES EXTERNAL INFRASTRUCTURE` because `docker info` confirmed neither gVisor `runsc` nor Firecracker is available on this Windows/WSL2 Docker Desktop host for per-execution kernel/microVM isolation.)*

---

## 1. Selected Isolation Architecture

Replaced in-container `ProcessBuilder` execution inside `velqon-backend-1` with a dedicated, independently managed **`sandbox` microservice** (`velqon/sandbox/`) communicating over a narrow, token-authenticated HTTP API (`POST /execute`, `GET /health`) on an isolated Docker network (`sandbox_net`).

- **Fail-Closed Backend (`SandboxRunner.java`)**: Local `ProcessBuilder` execution has been removed from `runTests()`. If `SANDBOX_URL` or `SANDBOX_AUTH_TOKEN` is missing, or if `sandbox` is unreachable/unhealthy, `SandboxRunner` throws `IllegalStateException` and never falls back to executing generated code inside `velqon-backend-1`.
- **No Docker Socket / No `--privileged`**: Neither `backend` nor `sandbox` mounts `/var/run/docker.sock` or runs `--privileged`.

## 2. Threat Model

- **Untrusted code**: LLM-generated Java/Maven/npm/Gradle code and tests may attempt secret exfiltration (`/proc/1/environ`, env vars), lateral movement (`mongo:27017`, `backend:8080`), outbound C2/exfiltration, filesystem tampering, fork bombs, or memory/CPU exhaustion.
- **Mitigations**:
  - `sandbox` has no MongoDB credentials, no `JWT_SECRET`, no Gemini/Anthropic API keys, and no shared filesystem with `backend` or `mongo`.
  - `sandbox` is attached **only** to `sandbox_net` (`internal: true`, no internet gateway, no route to `mongo`).
  - `SandboxServer` clears child process environment (`configureMinimalEnvironment`), enforces `ExecutionId` / path / command-token validation, caps payload size (`2 MB`, `100` files) and concurrency (`Semaphore(2)`), kills descendant process trees on timeout, and deletes every per-execution workspace in `finally`.

## 3. Components & Privileges

| Component | User / UID | Network(s) | Capabilities & RootFS | Secrets Held |
|---|---|---|---|---|
| `velqon-mongo-1` | `mongodb` | `app_net` | Standard `mongo:7 --auth` | `MONGO_ROOT_*` |
| `velqon-backend-1` | `velqon` (`999`) | `app_net`, `sandbox_net` | Standard | `MONGODB_URI`, `JWT_SECRET`, `GEMINI_API_KEY`, `SANDBOX_AUTH_TOKEN` |
| `velqon-sandbox-1` | `sandbox` (`999`) | `sandbox_net` (`internal: true`) ONLY | `cap_drop: ALL`, `no-new-privileges: true`, `read_only: true` | `SANDBOX_AUTH_TOKEN` only (stripped from child env) |
| `velqon-frontend-1` | `node` | `app_net` | Standard | None (`VITE_API_BASE_URL`) |

## 4. Files Created / Modified

- **Created**:
  - `velqon/sandbox/src/SandboxServer.java`
  - `velqon/sandbox/Dockerfile`
  - `velqon/sandbox/pom.xml`
- **Modified**:
  - `velqon/docker-compose.yml` (added `sandbox` service, `app_net`, `sandbox_net` with `internal: true`)
  - `velqon/.env.example` (added `SANDBOX_AUTH_TOKEN` placeholder)
  - `velqon/.env` (local only, gitignored; added generated `SANDBOX_AUTH_TOKEN`)
  - `velqon/backend/src/main/java/com/velqon/config/VelqonProperties.java` (added `sandbox.url`, `sandbox.authToken`)
  - `velqon/backend/src/main/resources/application.yml` (wired `SANDBOX_URL`, `SANDBOX_AUTH_TOKEN`)
  - `velqon/backend/src/main/java/com/velqon/sandbox/SandboxRunner.java` (fail-closed remote HTTP client + `RunResult.jacocoCsv`)
  - `velqon/backend/src/main/java/com/velqon/service/PipelineService.java` (reads JaCoCo CSV from `RunResult.jacocoCsv()`)
  - `velqon/backend/src/test/java/com/velqon/sandbox/SandboxRunnerTest.java` (unit tests for remote auth, fail-closed, token redaction)

## 5. Network Boundaries

- `app_net` (`bridge`): Connects `mongo`, `backend`, `frontend`. `sandbox` is **not** attached.
- `sandbox_net` (`bridge`, `internal: true`): Connects `backend` and `sandbox` only. Verified `Gateway=""` and `Internal=true` via `docker network inspect velqon_sandbox_net`. `sandbox` exposes **no** host ports (`8090/tcp` internal only).

## 6. Resource Restrictions

- Container-level (`docker inspect velqon-sandbox-1`): `Memory=1073741824` (1 GB), `NanoCpus=1000000000` (1.0 CPU), `PidsLimit=128`, `ReadonlyRootfs=true`, `CapDrop=["ALL"]`, `SecurityOpt=["no-new-privileges:true"]`.
- `tmpfs`: `/tmp/velqon-sandbox` (`512m`, `nosuid,nodev`), `/tmp` (`128m`, `nosuid,nodev`).
- Child JVM/Maven: `MAVEN_OPTS="-Xmx512m -XX:ActiveProcessorCount=1"`, timeout `120s` with `Process.descendants()` forcible termination.

## 7. Test Evidence

1. **Backend Unit Tests (`mvn clean test -B`)**: **52 / 52** passed (`0` failures, `0` errors, `0` skipped), including 8 tests in `SandboxRunnerTest` covering remote auth header, fail-closed when unconfigured, fail-closed on unreachable sandbox with token redaction, path traversal, and command injection.
2. **Container & Network Inspection**:
   - `velqon-sandbox-1`: `Up (healthy)`, `uid=999(sandbox)`, `ReadOnly=true`, `CapDrop=["ALL"]`, `SecOpt=["no-new-privileges:true"]`, `Mem=1073741824`, `NanoCpus=1000000000`, `Pids=128`.
   - `velqon_sandbox_net`: `Internal=true`.
   - Unauthenticated `POST http://sandbox:8090/execute` from `velqon-backend-1`: returned `401 Unauthorized`.
3. **Live Harmless Isolation Test (`IsolationVerifyTest` inside `velqon-sandbox-1`)**:
   - Returned `STATUS=200`, `{"passed":true,"exitCode":0}` (`1` test run, `0` failures):
     - Verified `user.name == "sandbox"` (non-root).
     - Verified `GEMINI_API_KEY`, `JWT_SECRET`, `SPRING_DATA_MONGODB_URI`, `SANDBOX_AUTH_TOKEN` are all `null` in child process env.
     - Verified `/app/app.jar` does not exist and writing `/readonly-test.txt` throws (`read_only: true`).
     - Verified TCP connect to `mongo:27017` fails and outbound TCP connect to `1.1.1.1:80` fails.
     - Verified `/tmp/velqon-sandbox` is empty (`total 0`) immediately after execution.
4. **Backend API Compatibility**: `POST /api/auth/login` + `GET /api/projects` returned `15` existing projects for `demo-verify`; `mongo_data` preserved.

## 8. Remaining Infrastructure Requirements & Known Limitations

- **Runtime Kernel Isolation (`gVisor` / `Firecracker`)**: `docker info` on this host lists only `runc`, `io.containerd.runc.v2`, and `nvidia`. Deploying on a Linux host with `runsc` (gVisor) or Kata/Firecracker (`runtime: runsc` on `sandbox` service or ephemeral Kubernetes `Job` pods with `runtimeClassName: gvisor`) is required for hardware/syscall-level per-execution isolation.
- **Shared Sandbox Container**: While workspaces, env vars, and network are isolated, up to 2 concurrent executions share the `velqon-sandbox-1` container's `sandbox` UID (`999`) and `runc` kernel.
- **Pre-cached Dependencies Only**: Because `sandbox_net` is `internal: true` (offline), Maven projects using dependencies outside the pre-cached JUnit 5 / Surefire / JaCoCo set cannot download new artifacts from Maven Central at runtime.
