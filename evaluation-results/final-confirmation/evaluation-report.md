# VELQON Final Full-Suite Confirmation Report (`gemini-3.5-flash-lite`)

- **Model**: `gemini-3.5-flash-lite` (`LLM_PROVIDER=gemini`, `DEMO_MODE=false`)
- **Total Benchmarks (`N`)**: 15 (`k = 1`, `maxDebugRetries = 3`)
- **First-Attempt Pass Rate**: **40.0%** (`6 / 15`)
- **Final Pass Rate (`pass@1`)**: **66.7%** (`10 / 15`)
- **Pass Rate Excluding Transient `503` Errors**: **83.3%** (`10 / 12`)
- **JSON Parsing / Truncation Failures**: **0 / 15**
- **API `503` Errors / `429` Errors**: `3` (`02`, `07`, `11`) / `0`
- **Genuine Test Failures After Retries**: `2` (`13-cron-matcher`, `14-event-scheduler`)
- **Average Retries Needed**: `0.87`
- **Average Total Time / Benchmark**: `59,552 ms` (`Analyze: 6,131`, `Generate: 14,876`, `Test: 4,203`, `Debug: 27,576`)
- **Token Usage**: Not aggregated in `EvaluationReport` / `results.csv`.

## Breakdown by Difficulty

- **EASY (`01`–`05`)**: `4 / 5` (**80.0%**) — 1 transient `503` (`02-palindrome`)
- **MEDIUM (`06`–`10`)**: `4 / 5` (**80.0%**) — 1 transient `503` (`07-todo-manager`)
- **HARD (`11`–`15`)**: `2 / 5` (**40.0%**) — 1 transient `503` (`11-lru-cache`), 2 test failures (`13`, `14`), `12-expr-evaluator` and `15-rate-limiter` passed

## Individual Benchmark Results

| ID | Difficulty | First Attempt | After Retries | Retries | Total (ms) | Outcome / Failure Category |
|---|---|---|---|---|---|---|
| `01-calculator` | EASY | **Yes** | **Yes** | 0 | 35,968 | Passed |
| `02-palindrome` | EASY | No | No | 0 | 38,293 | API Error (`503 UNAVAILABLE`) |
| `03-temperature-converter` | EASY | **Yes** | **Yes** | 0 | 20,746 | Passed |
| `04-password-validator` | EASY | No | **Yes** | 3 | 63,226 | Passed after 3 retries |
| `05-stack-queue` | EASY | **Yes** | **Yes** | 0 | 24,589 | Passed |
| `06-shopping-cart` | MEDIUM | **Yes** | **Yes** | 0 | 29,327 | Passed |
| `07-todo-manager` | MEDIUM | No | No | 0 | 50,635 | API Error (`503 UNAVAILABLE`) |
| `08-bank-account` | MEDIUM | **Yes** | **Yes** | 0 | 20,374 | Passed |
| `09-url-shortener` | MEDIUM | **Yes** | **Yes** | 0 | 19,673 | Passed |
| `10-inventory-tracker` | MEDIUM | No | **Yes** | 1 | 89,174 | Passed after 1 retry |
| `11-lru-cache` | HARD | No | No | 0 | 36,934 | API Error (`503 UNAVAILABLE`) |
| `12-expr-evaluator` | HARD | No | **Yes** | 2 | 103,878 | Passed after 2 retries |
| `13-cron-matcher` | HARD | No | No | 3 | 170,159 | Tests failed after 3 retries |
| `14-event-scheduler` | HARD | No | No | 3 | 93,709 | Tests failed after 3 retries |
| `15-rate-limiter` | HARD | No | **Yes** | 1 | 96,600 | Passed after 1 retry |
