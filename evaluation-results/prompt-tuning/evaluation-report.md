# VELQON Targeted Prompt-Tuning Evaluation (`11-lru-cache`, `12-expr-evaluator`, `13-cron-matcher`)

- **Model**: `gemini-3.5-flash-lite` (`LLM_PROVIDER=gemini`, `DEMO_MODE=false`, `k = 1`)
- **Benchmarks Evaluated**: `3` (`11-lru-cache`, `12-expr-evaluator`, `13-cron-matcher`)
- **First-Attempt Pass Rate**: **33.3%** (`1 / 3`)
- **Final Pass Rate (`pass@1`)**: **100.0%** (`3 / 3`)
- **Average Retries Needed**: `0.67`

## Before vs. After Prompt Tuning (Targeted 3 Benchmarks)

| Benchmark | Previous Outcome | New First Attempt | New Final (`pass@1`) | New Retries | New Total (ms) |
|---|---|---|---|---|---|
| `11-lru-cache` | Failed (`Unexpected '['` JSON error) | **Passed** | **Passed** | `0` | `60,348` |
| `12-expr-evaluator` | Failed (`Tests failed after 3 retries`) | Failed | **Passed** | `1` | `46,099` |
| `13-cron-matcher` | Failed (`Unexpected '['` JSON error) | Failed | **Passed** | `1` | `50,773` |
| **Subset Total (`N=3`)** | **0 / 3 (0.0%)** | **1 / 3 (33.3%)** | **3 / 3 (100.0%)** | **0.67 avg** | **52,407 avg** |
