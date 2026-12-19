# VELQON — Think · Build · Deploy

An AI-driven SDLC assistant that takes a natural-language requirement through:
**Analyze → Plan → Generate Code → Debug-Test Loop → Documentation → Developer Review → Docker/Git Deployment**.

## Architecture
- **Frontend**: React (Vite) — `frontend/`
- **Backend**: Java 21 + Spring Boot 3 — `backend/`
  - `llm/Prompts` — Prompt builder with structured JSON contracts
  - `llm/LlmClient` — Anthropic Messages API connector
  - `llm/ResponseValidator` — JSON & path-safety validator
  - `sandbox/SandboxRunner` — Isolated workspace & command runner with timeouts
  - `service/PipelineService` — SDLC orchestrator & retry loop
  - `controller/PipelineController` — 9 REST endpoints (`create`, `analyze`, `generate`, `tests`, `debug`, `docs`, `deploy`, `status`, `download`)
- **Database**: MongoDB (`projects` collection)

## Quick Start
1. Copy `.env.example` to `.env` and set `ANTHROPIC_API_KEY`.
2. Run with Docker Compose:
   ```bash
   docker compose up --build
   ```
3. Open `http://localhost:5173` (frontend) and `http://localhost:8080/api/projects` (backend).
