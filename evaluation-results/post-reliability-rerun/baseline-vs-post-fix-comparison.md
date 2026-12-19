# VELQON Baseline vs. Post-Reliability Comparison (`N=15`, `k=1`, `gemini-3.5-flash-lite`)

| Metric | Baseline | Post-Reliability Rerun | Delta |
|---|---|---|---|
| **First-Attempt Pass Rate** | **33.3%** (`5 / 15`) | **73.3%** (`11 / 15`) | **+40.0 pp** |
| **Final Pass Rate (`pass@1`)** | **40.0%** (`6 / 15`) | **80.0%** (`12 / 15`) | **+40.0 pp (2x)** |
| **Pass Rate Excluding `503` Errors** | **75.0%** (`6 / 8`) | **80.0%** (`12 / 15`) | **+5.0 pp** |
| **Transient `503` API Errors** | `7` | **`0`** | **-7 (eliminated)** |
| **JSON Truncation Failures** | `1` (`08-bank-account`) | **`0`** | **-1 (fixed by 8192 tokens)** |
| **JSON Format Failures (`Unexpected '['`)** | `1` (`05-stack-queue`) | `2` (`11-lru-cache`, `13-cron-matcher`) | `+1` |
| **Genuine Test Failures After Retries** | `0` | `1` (`12-expr-evaluator`) | `+1` |
| **Average Retries Needed** | `0.13` | `0.27` | `+0.14` |
| **Average Total Time / Benchmark** | `31,320 ms` | `30,125 ms` | `-1,195 ms` |
| **Avg Analyze / Generate / Test / Debug (ms)** | `7,084 / 7,223 / 1,966 / 9,540` | `6,701 / 12,862 / 4,549 / 4,442` | Debug `-53%` |
| **Token Usage** | Not aggregated in `EvaluationReport` | Not aggregated in `EvaluationReport` | *(stored per-call in `prompt_logs`)* |

## Breakdown by Difficulty

- **EASY (`01`–`05`)**: `3 / 5` (60.0%) -> **`5 / 5` (100.0%)**
- **MEDIUM (`06`–`10`)**: `1 / 5` (20.0%) -> **`5 / 5` (100.0%)**
- **HARD (`11`–`15`)**: `2 / 5` (40.0%) -> **`2 / 5` (40.0%)**

## Key Takeaways

1. **Bounded Exponential Backoff Eliminated All `503` Failures**: Transient Gemini `503 UNAVAILABLE` errors dropped from **7 / 15** to **0 / 15**.
2. **8,192 Output Tokens Eliminated Truncation**: `08-bank-account` passed on the first attempt (`31,008 ms`) instead of truncating at column 5269.
3. **Pre-Warmed `.m2` + Debug Trimming Cut Debug Time by 53%**: Average debug latency dropped from `9,540 ms` to `4,442 ms`.
4. **Remaining Failure Modes (`3 / 15`, all `HARD`)**:
   - `11-lru-cache` & `13-cron-matcher`: Gemini emitted a malformed JSON line starting with `[` (likely an unquoted/invalid key around `analyzePrompt` lines 7–8).
   - `12-expr-evaluator`: Generated code compiled and ran tests, but failed assertions after 3 debug retries.
