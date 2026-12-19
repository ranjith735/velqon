# VELQON — Phase 1.3: Sandbox Security Remediation Report

- **Date**: 2026-12-14
- **Final Verdict**: **`REMEDIATION VERIFIED — all three findings fixed and independently tested.`**
- **Important Kernel-Isolation Note**: While all three Phase 1.2 actionable findings are fixed and verified, this host uses Docker `runc` (not gVisor `runsc` or Firecracker); shared-kernel isolation across containers and UID `999` sharing across concurrent sandbox runs remain an infrastructure limitation until deployed with `runsc`/Firecracker.

---

## Summary Table

| Finding | Original Severity | Status | Evidence |
|---|---|---|---|
| Backend reachable from sandbox | **HIGH** | **PASS** | `velqon-backend-1` attached to `app_net` only; `velqon-sandbox-1` cannot resolve `backend`/`mongo` or connect to `172.23.0.5:8080` (`curl` exit 6/7); `backend -> sandbox-proxy -> sandbox` returned `STATUS=200`, `passed=true`. |
| JaCoCo symlink traversal | **MEDIUM** | **PASS** | `SandboxServer.readJacocoCsv` (`SandboxServer.java:161-185`) resolves `toRealPath()`, rejects symlinks (`Files.isSymbolicLink`), escapes, and non-regular files; verified by `SandboxServerTest` (`8/8` passed). |
| Maven offline enforcement | **LOW** | **PASS** | `SandboxServer.parseAndValidateCommand` (`SandboxServer.java:220-255`) injects `-o` on all `mvn` commands and rejects `-Doffline=false`, `-Dmaven.repo.local`, `-s`/`--settings`, `-gs`/`--global-settings`; verified by `SandboxServerTest` (`8/8` passed). |

---

## 1. Exact Files Changed

- **Modified**:
  - `velqon/docker-compose.yml`: Removed `sandbox_net` from `backend` (`app_net` only); added unprivileged `sandbox-proxy` (`nginxinc/nginx-unprivileged:1.27-alpine`, `uid=101`, `read_only: true`, `cap_drop: [ALL]`, `no-new-privileges: true`, `mem_limit: 64m`, `cpus: 0.25`, no host ports) bridging `app_net` -> `sandbox:8090` over `sandbox_net`; updated `SANDBOX_URL=http://sandbox-proxy:8090`.
  - `velqon/sandbox/src/SandboxServer.java`: Updated `readJacocoCsv()` with `toRealPath()` + symlink/regular-file checks, and `parseAndValidateCommand()` with mandatory `-o` offline enforcement and override rejection.
- **Created**:
  - `velqon/sandbox/nginx.conf`: Minimal stateless `proxy_pass http://sandbox:8090` config (`client_max_body_size 3m`, `/tmp` temp paths).
  - `velqon/sandbox/test/SandboxServerTest.java`: 8 unit tests for `readJacocoCsv` and `parseAndValidateCommand`.

---

## 2. Docker Network Topology (Before vs. After)

- **Before**:
  - `app_net`: `mongo`, `backend`, `frontend`
  - `sandbox_net` (`internal: true`): `backend`, `sandbox` -> `sandbox` could reach `backend:8080` over `sandbox_net`.
- **After**:
  - `app_net`: `mongo`, `backend`, `frontend`, `sandbox-proxy`
  - `sandbox_net` (`internal: true`): `sandbox-proxy`, `sandbox`
  - `backend` is **not** on `sandbox_net`; `sandbox` has no DNS or IP route to `backend` or `mongo`, and `sandbox-proxy` exposes only `proxy_pass http://sandbox:8090` (no backend endpoints, no secrets, no host ports).

---

## 3. Exact Tests Executed & Results

1. **`docker compose -f velqon/docker-compose.yml config -q`**: Passed (`COMPOSE_CONFIG_VALID=true`).
2. **`SandboxServerTest` (`javac` + `java SandboxServerTest` in `maven:3.9-eclipse-temurin-21`)**: **8 / 8** passed (`ALL_SANDBOX_SERVER_TESTS_PASSED=8`):
   - Valid CSV inside workspace (`PASS`)
   - Missing CSV returns `""` (`PASS`)
   - Symlink `jacoco.csv` pointing outside workspace rejected (`PASS`)
   - Symlinked parent directory `target/site/jacoco` pointing outside workspace rejected (`PASS`)
   - Non-regular file (directory) at `jacoco.csv` rejected (`PASS`)
   - `mvn` commands receive `-o` offline mode (`PASS`)
   - `-Doffline=false`, `-Dmaven.repo.local`, `--settings` bypasses rejected (`PASS`)
   - Unsupported commands (`bash`, `&&`) rejected (`PASS`)
3. **Backend Unit Tests (`mvn test -Dtest=SandboxRunnerTest,PipelineServiceTest,JwtServiceTest -B`)**: **18 / 18** passed (`0` failures, `0` errors, `0` skipped).
4. **Runtime Connectivity & Security Verification**:
   - `velqon-sandbox-1 -> backend:8080` (DNS): `curl: (6) Could not resolve host: backend` (`SANDBOX_TO_BACKEND_BLOCKED`).
   - `velqon-sandbox-1 -> 172.23.0.5:8080` (backend `app_net` IP): `curl: (7) Failed to connect to 172.23.0.5 port 8080` (`SANDBOX_TO_BACKEND_IP_BLOCKED`).
   - `velqon-sandbox-1 -> mongo:27017`: `curl: (6) Could not resolve host: mongo` (`SANDBOX_TO_MONGO_BLOCKED`).
   - `backend -> sandbox-proxy:8090 -> sandbox:8090` (`IsolationVerifyTest` harmless JUnit execution): `STATUS=200`, `{"passed":true,"exitCode":0}` (`1` test run, `0` failures, `29,285 ms`).
   - `frontend` (`http://localhost:5173`): `HTTP 200`.
   - `backend -> mongo`: Authenticated `GET /api/projects` returned `15` existing projects.
   - `velqon-sandbox-proxy-1`: `uid=101(nginx)`, `ReadOnly=true`, `CapDrop=["ALL"]`, `SecOpt=["no-new-privileges:true"]`, `Ports={}`.
   - No Docker socket or `--privileged` container used.

---

## 4. Remaining Limitations & Behavior Preservation

- **Kernel Isolation**: Host uses `runc` rather than gVisor (`runsc`) or Firecracker; per-execution kernel/microVM isolation requires deploying on a gVisor/Firecracker-capable Linux host.
- **Behavior Preserved**: All existing Java 21, Spring Boot, React + Vite, MongoDB auth (`velqon_app`), Gemini config, and REST API contracts remain intact.
