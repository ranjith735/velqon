# VELQON — Deployment Readiness Audit

## F. Deployment Readiness Assessment

**Status**: **NOT READY FOR PRODUCTION**

### 1. Real Deployment vs. Simulated Deployment
- **Finding (HIGH)**: Real deployment is **NOT implemented**.
- **Exact File**: `velqon/backend/src/main/java/com/velqon/service/PipelineService.java` (lines 260–289), `velqon/backend/src/main/java/com/velqon/model/DeploymentDocument.java` (lines 1–36).
- **Evidence**:
  - `PipelineService.deploy(String projectId, boolean approved)` validates tests/security scan and then sets:
    `"Deployment approved and package prepared for Docker/Git target (" + project.getFiles().size() + " files)."`
  - It persists a `DeploymentDocument` (`target = "docker-git"`, `approved = true`) in MongoDB and sets `project.setStatus(ProjectStatus.DEPLOYED)`.
  - There is **no** Git client/push (`jgit` or `git`), **no** Docker image build/push, **no** cloud/Kubernetes/SSH deployment adapter, **no** deployment credentials configuration, **no** failure/rollback mechanism, and **no** live deployment health verification.
- **Actual Impact**: Users clicking "Approve & Deploy" see a `DEPLOYED` status in the UI, even though nothing was pushed to Git or deployed to any runtime environment.

### 2. Approval Gate Enforcement
- **Finding (HIGH)**:
  - `PipelineService.deploy(projectId, approved)` checks `if (!approved && !project.isReviewApproved())`. Sending `{"approved": true}` in `POST /api/projects/{id}/deploy` sets `reviewApproved = true` without requiring a prior review step.
  - `deploy()` checks `project.getAiReviewJson()` is non-blank, but does not verify `"approved": true` inside the AI review JSON.

### 3. Container & Environment Configuration
- **CRITICAL — Hardcoded JWT Secret Fallback**: `application.yml` (line 36) defaults `JWT_SECRET` to a dev string, and `docker-compose.yml` does not pass `JWT_SECRET` to `backend`.
- **CRITICAL — Exposed Key in `.env.example`**: Line 4 of `.env.example` contains a non-placeholder `ANTHROPIC_API_KEY` value.
- **CRITICAL — Unauthenticated MongoDB**: `docker-compose.yml` runs `mongo:7` with no auth credentials and binds `27017:27017` on the host.
- **HIGH — Root Container Execution**: `backend/Dockerfile` runs `java -jar app.jar` as `root` with `maven:3.9-eclipse-temurin-21` as the runtime image.
- **HIGH — `vite preview` in Production Container**: `frontend/Dockerfile` serves the frontend via `CMD ["npm", "run", "preview"]` instead of Nginx or a production static web server, and `VITE_API_BASE_URL` is baked as `http://localhost:8080`.
- **MEDIUM — Missing Healthchecks, Resource Limits & TLS**: `docker-compose.yml` has no `healthcheck`, no `mem_limit`/`cpus` limits, and no TLS/reverse-proxy configuration.

### 4. Missing Production Deployment Capabilities
1. Real Git repository push / PR creation or container registry + target deployment integration.
2. Deployment rollback & failure state recovery.
3. Externalized secrets management (Vault / KMS / mandatory env vars without dev fallbacks).
4. Non-root runtime containers, Nginx frontend serving, and TLS termination.
5. Automated backup/restore strategy for `mongo_data` volume.
