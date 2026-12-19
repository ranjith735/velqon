# VELQON — Extensible Model Provider Registry Report

- **Date**: 2026-12-15
- **Files**: `ModelProviderRegistry.java`, `ModelSelector.java`, `VelqonProperties.java`, `application.yml`, `PipelineController.java`, `ModelRegistryPanel.jsx`

## 1. Supported Providers & Honest Availability
`ModelProviderRegistry` inspects actual server-side API keys (never exposing keys to the frontend):
- **Live Integrated Providers**:
  - `gemini` (`Google Gemini`, `gemini-3.5-flash-lite`, `429`/`503` retry + backoff) — `configured: true`, `active: true`
  - `anthropic` (`Anthropic Claude`, `claude-sonnet-4-20250514`) — `configured: true` (when `ANTHROPIC_API_KEY` is set)
- **Extensible Registry Entries** (configured via env vars `OPENAI_API_KEY`, `DEEPSEEK_API_KEY`, `MISTRAL_API_KEY`, `XAI_API_KEY`, `OPENROUTER_API_KEY`):
  - Currently `configured: false` in live environment (`OPENAI_API_KEY` etc. unset); UI displays `NOT CONFIGURED` and blocks selection of unconfigured providers (`400 Bad Request` on backend if requested).

## 2. Verification
- `QuotaAndSubscriptionServiceTest.modelProviderRegistry_reportsOnlyActuallyConfiguredProviders`: `PASS`.
- Live `GET /api/projects/models`: `gemini:True,anthropic:True,openai:False,deepseek:False,mistral:False,xai:False,openrouter:False`.
