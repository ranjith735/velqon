# VELQON Final Post-Fixes Full Benchmark Evaluation Report (`gemini-3.5-flash-lite`)

- **Model**: `gemini-3.5-flash-lite` (`LLM_PROVIDER=gemini`, `DEMO_MODE=false`)
- **Total Benchmarks (`N`)**: 15 (`k = 1`, `maxDebugRetries = 3`, sequential execution)
- **First-Attempt Pass Rate**: **60.0%** (`9 / 15`)
- **Final Pass Rate (`pass@1`)**: **80.0%** (`12 / 15`)
- **Pass Rate Excluding Transient `503` Errors**: **92.3%** (`12 / 13`)
- **JSON Parsing / Truncation Failures**: **1 / 15** (`10-inventory-tracker`)
- **Maven Dependency Validation Errors**: **0 / 15**
- **API `503` Errors / `429` Errors**:
  - Benchmark-level failures due to `503 UNAVAILABLE` retry exhaustion: **2** (`03-temperature-converter`, `14-event-scheduler`)
  - Total transient `503` warnings logged by `GeminiLlmClient` during run: **39** (37 recovered via retry/backoff)
  - `429` errors: **0**
- **Genuine Generated-Code / Test Failures After Retries**: **0 / 15** (all 12 benchmarks that reached test execution passed)
- **Average Debug Retries Needed**: **0.33** (`5` total retries across `15` benchmarks)
- **Average Total Time / Benchmark**: **88,005 ms** (`88.01 s`)
- **Phase-Wise Average Latency**:
  - `Analyze`: **31,903.6 ms**
  - `Generate`: **28,296.2 ms**
  - `Test`: **4,641.2 ms**
  - `Debug`: **11,823.3 ms**
- **Token Usage**: Not reliably available (`EvaluationReport` and `results.csv` do not aggregate per-benchmark token counts).

## Breakdown by Difficulty

- **EASY (`01`–`05`)**: **80.0%** (`4 / 5` final; `3 / 5` = `60.0%` first-attempt) — `03-temperature-converter` failed on Gemini `503 UNAVAILABLE`; `02-palindrome` passed after `2` debug retries.
- **MEDIUM (`06`–`10`)**: **80.0%** (`4 / 5` final; `4 / 5` = `80.0%` first-attempt) — `10-inventory-tracker` failed on LLM JSON syntax error (`Unexpected character 'S'`).
- **HARD (`11`–`15`)**: **80.0%** (`4 / 5` final; `2 / 5` = `40.0%` first-attempt) — `11-lru-cache` & `15-rate-limiter` passed on first attempt; `12-expr-evaluator` passed after `1` retry; `13-cron-matcher` passed after `2` retries; `14-event-scheduler` failed on Gemini `503 UNAVAILABLE`.

## Per-Benchmark Results

| ID | Difficulty | First Attempt | Final Result | Retries | Analyze (ms) | Generate (ms) | Test (ms) | Debug (ms) | Total (ms) | Outcome / Failure Category |
|---|---|---|---|---:|---:|---:|---:|---:|---:|---|
| `01-calculator` | EASY | **Yes** | **Pass** | 0 | 10,040 | 28,668 | 11,823 | 0 | 50,532 | Passed |
| `02-palindrome` | EASY | No | **Pass** | 2 | 102,950 | 17,061 | 5,268 | 82,463 | 207,743 | Passed after 2 debug retries |
| `03-temperature-converter` | EASY | No | **Fail** | 0 | 7,527 | 0 | 0 | 0 | 103,620 | Provider capacity (`503 UNAVAILABLE`) |
| `04-password-validator` | EASY | **Yes** | **Pass** | 0 | 157,885 | 17,786 | 4,835 | 0 | 180,510 | Passed |
| `05-stack-queue` | EASY | **Yes** | **Pass** | 0 | 26,388 | 10,904 | 4,109 | 0 | 41,402 | Passed |
| `06-shopping-cart` | MEDIUM | **Yes** | **Pass** | 0 | 36,486 | 71,596 | 5,129 | 0 | 113,211 | Passed |
| `07-todo-manager` | MEDIUM | **Yes** | **Pass** | 0 | 9,514 | 47,194 | 5,198 | 0 | 61,908 | Passed |
| `08-bank-account` | MEDIUM | **Yes** | **Pass** | 0 | 9,583 | 22,349 | 4,534 | 0 | 36,467 | Passed |
| `09-url-shortener` | MEDIUM | **Yes** | **Pass** | 0 | 9,054 | 37,685 | 4,871 | 0 | 51,611 | Passed |
| `10-inventory-tracker` | MEDIUM | No | **Fail** | 0 | 8,346 | 0 | 0 | 0 | 22,437 | LLM JSON error (`Unexpected character 'S'`) |
| `11-lru-cache` | HARD | **Yes** | **Pass** | 0 | 3,593 | 74,227 | 6,495 | 0 | 84,316 | Passed |
| `12-expr-evaluator` | HARD | No | **Pass** | 1 | 8,844 | 66,868 | 6,579 | 14,475 | 96,767 | Passed after 1 debug retry |
| `13-cron-matcher` | HARD | No | **Pass** | 2 | 64,748 | 15,964 | 4,823 | 80,411 | 165,949 | Passed after 2 debug retries |
| `14-event-scheduler` | HARD | No | **Fail** | 0 | 13,261 | 0 | 0 | 0 | 73,175 | Provider capacity (`503 UNAVAILABLE`) |
| `15-rate-limiter` | HARD | **Yes** | **Pass** | 0 | 10,335 | 14,141 | 5,954 | 0 | 30,431 | Passed |

## Remaining Failure Root Causes

1. **Provider capacity / infrastructure (`2` failures: `03-temperature-converter`, `14-event-scheduler`)**:
   - Gemini `gemini-3.5-flash-lite` returned `503 UNAVAILABLE` ("high demand") across all 5 retry attempts during the Generate phase.
2. **LLM generation / JSON formatting (`1` failure: `10-inventory-tracker`)**:
   - Gemini emitted malformed JSON (`Unexpected character ('S' (code 83)): was expecting comma to separate Object entries` at line 18, column 2289) during the Generate phase, which `ResponseValidator` correctly rejected.
3. **Application implementation issues**: `0` failures.
4. **Evaluation infrastructure issues**: `0` failures.
