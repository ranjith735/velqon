# VELQON — Phase 1.2: Independent Sandbox Security Verification

- **Date**: 2026-12-14
- **Audit Mode**: Strict Read-Only Security Verification
- **Overall Sandbox Security Verdict**: **`REQUIRES EXTERNAL INFRASTRUCTURE`**

*(Container, network, capability, read-only rootfs, resource-limit, and fail-closed backend controls are verified `PASS`. Final status is `REQUIRES EXTERNAL INFRASTRUCTURE` because gVisor `runsc` / Firecracker is not available on this host for per-execution kernel isolation, and `sandbox -> backend:8080` TCP reachability exists on `sandbox_net`.)*

---

## 1. Sandbox API Security (`SandboxServer.java`)

| Check | Result | Evidence |
|---|---|---|
| Auth enforced on `/execute` | **PASS** | `SandboxServer.java:75-81` checks `X-Sandbox-Token` via constant-time `MessageDigest.isEqual`; live unauth `POST /execute` returned `401`. |
| `/health` exposes no secrets | **PASS** | `SandboxServer.java:58-68` returns only `{"status":"UP"}` or `503`. |
| Request body size bounded | **PASS** | `SandboxServer.java:90` (`readLimited(..., MAX_TOTAL_BYTES + 65_536)`). |
| Execution timeout bounded | **PASS** | `SandboxServer.java:141` caps caller timeout at `Math.min(req.timeoutSeconds, 300)`. |
| Malformed requests rejected | **PASS** | `SandboxServer.java:244-273, 211-215` enforces strict `JsonParser`, `sanitizeExecutionId`, and `ALLOWED_EXECUTABLES` (`mvn`, `npm`, `gradle`). |
| Concurrent workspace isolation | **PASS** | `SandboxServer.java:93` appends random UUID suffix per execution (`executionId + "-" + UUID`). |
| Path traversal prevented | **PASS** | `SandboxServer.java:122-128` blocks `..`, leading `/`, and normalized path escapes. |
| Symlink escape in `jacoco.csv` read | **FAIL (MEDIUM)** | `SandboxServer.java:161-170` (`readJacocoCsv`) reads `workDir.resolve("target/site/jacoco/jacoco.csv")` without `toRealPath().startsWith(workDir.toRealPath())`; a symlinked `jacoco.csv` could read another readable file inside the sandbox container. |
| Service files protected | **PASS** | `ReadonlyRootfs=true` prevents modifying `/app`. |
| Logs free of tokens/env | **PASS** | `docker logs velqon-sandbox-1` shows only `VELQON SandboxServer listening on port 8090`. |

---

## 2. Container Security (`velqon-sandbox-1`, `docker-compose.yml`)

| Check | Result | Evidence |
|---|---|---|
| Non-root user | **PASS** | `docker exec velqon-sandbox-1 id` -> `uid=999(sandbox)`. |
| Read-only root filesystem | **PASS** | `docker inspect` -> `ReadonlyRootfs=true`; `touch /home/sandbox/.m2/test-rw` failed (`Read-only file system`). |
| No Docker socket / privileged | **PASS** | `Privileged=false`, `Binds=null`, `Mounts=[]`. |
| Capabilities dropped & no-new-privileges | **PASS** | `CapDrop=["ALL"]`, `SecurityOpt=["no-new-privileges:true"]`. |
| CPU, memory, PID limits | **PASS** | `Mem=1073741824` (1 GB), `NanoCpus=1000000000` (1 CPU), `Pids=128`. |
| No host ports exposed | **PASS** | `PortBindings={}` (`8090/tcp` internal only). |
| Internal network isolation | **PASS** | `docker network inspect velqon_sandbox_net` -> `Internal=true`, `Gateway=""`. |
| No route to MongoDB | **PASS** | `velqon-mongo-1` is on `app_net` only; `IsolationVerifyTest` confirmed `mongo:27017` connect fails. |
| No route to Backend | **FAIL (HIGH)** | `velqon-backend-1` is attached to both `app_net` and `sandbox_net` and listens on `0.0.0.0:8080`, so `velqon-sandbox-1` can reach `backend:8080` (public `/api/auth/**` endpoints) over `sandbox_net`. |
| Unexpected writable mounts | **PASS** | Only `tmpfs` `/tmp` (`128m`) and `/tmp/velqon-sandbox` (`512m`), both `rw,nosuid,nodev`. |

**Ordinary Docker vs. gVisor/Firecracker**: `velqon-sandbox-1` uses `runc`, meaning processes share the host Linux kernel and up to 2 concurrent executions share UID `999`. It does not provide gVisor (`runsc`) user-space syscall interception or Firecracker hardware VM isolation.

---

## 3. Execution Security (`SandboxServer.java`, `sandbox/Dockerfile`)

| Check | Result | Evidence |
|---|---|---|
| Child env controlled / no backend secrets | **PASS** | `configureMinimalEnvironment` clears env; `IsolationVerifyTest` verified `GEMINI_API_KEY`, `JWT_SECRET`, `SPRING_DATA_MONGODB_URI`, `SANDBOX_AUTH_TOKEN` are `null`. |
| Outbound network blocked | **PASS** | `IsolationVerifyTest` confirmed `1.1.1.1:80` connect fails (`Internal=true`). |
| Maven offline mode enforced | **FAIL (LOW)** | `parseAndValidateCommand` allows `mvn test` without injecting `-o`; uncached artifacts stall until DNS/connect fails instead of failing fast offline. |
| Dependency cache read-only | **PASS** | `/home/sandbox/.m2` is on `ReadonlyRootfs=true` (verified unwritable at runtime). |
| Timeout kills process tree | **PASS** | `destroyProcessTree` terminates `process.descendants()` + `process`. |
| Output & disk bounded, cleanup | **PASS** | `MAX_OUTPUT_CHARS=32768`, `tmpfs` `512m`/`128m`, `cleanupDir` in `finally` (verified `/tmp/velqon-sandbox` empty after run). |

---

## 4. Backend Integration (`SandboxRunner.java`, `PipelineService.java`)

| Check | Result | Evidence |
|---|---|---|
| No local `ProcessBuilder` fallback | **PASS** | `ProcessBuilder` removed from `SandboxRunner.java`; `runTests` only calls HTTP `transport.send`. |
| Missing config / unavailable fails closed | **PASS** | `SandboxRunner.java:70-75, 102-116` throws `IllegalStateException`; `SandboxRunnerTest` (`8/8` passed) verified. |
| Failed execution blocks deployment | **PASS** | `PipelineService.executeSolution` catches exception, sets `FAILED`, leaves `testsPassed=false`; `deploy()` requires `testsPassed=true`. |
| JaCoCo accepted from execution result | **PASS** | `PipelineService.java:402-415` parses `RunResult.jacocoCsv()` via `parseJacocoCsvOrNull`. |
| Execution output bounded before persistence | **PASS** | `SandboxServer` caps output at 32 KB; `TargetedDebugHelper.trimMavenNoise` trims before LLM debug prompts. |

---

## 5. Summary of Remaining Findings

1. **CRITICAL / INFRA**: Lack of gVisor (`runsc`) or Firecracker per-execution kernel/VM isolation on the current host; concurrent executions share `runc` kernel and UID `999`.
2. **HIGH**: `sandbox` can reach `backend:8080` over `sandbox_net` because `backend` binds `0.0.0.0:8080` on both `app_net` and `sandbox_net`.
3. **MEDIUM**: `SandboxServer.readJacocoCsv` does not verify `toRealPath()` against symlink traversal inside `workDir`.
4. **LOW**: `SandboxServer` does not force Maven `-o` (offline) flag when `command` starts with `mvn`.
