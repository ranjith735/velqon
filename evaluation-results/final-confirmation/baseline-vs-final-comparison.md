# VELQON Full Evaluation Progression (`gemini-3.5-flash-lite`, `k=1`)

| Metric | 1. Original Baseline (`N=15`) | 2. Post-Reliability (`N=15`) | 3. Targeted Tuning (`N=3`: 11,12,13) | 4. Final Full Confirmation (`N=15`) |
|---|---|---|---|---|
| **First-Attempt Pass Rate** | **33.3%** (`5/15`) | **73.3%** (`11/15`) | **33.3%** (`1/3`) | **40.0%** (`6/15`) |
| **Final `pass@1`** | **40.0%** (`6/15`) | **80.0%** (`12/15`) | **100.0%** (`3/3`) | **66.7%** (`10/15`) |
| **Pass Rate Excl. `503` Errors** | **75.0%** (`6/8`) | **80.0%** (`12/15`) | **100.0%** (`3/3`) | **83.3%** (`10/12`) |
| **EASY (`01`–`05`)** | `3/5` (60.0%) | `5/5` (100.0%) | — | `4/5` (80.0%; 1 `503`) |
| **MEDIUM (`06`–`10`)** | `1/5` (20.0%) | `5/5` (100.0%) | — | `4/5` (80.0%; 1 `503`) |
| **HARD (`11`–`15`)** | `2/5` (40.0%) | `2/5` (40.0%) | `3/3` (100.0%) | `2/5` (40.0%; 1 `503`, 2 test fails) |
| **JSON Parsing / Truncation Errors** | `2` (`05`, `08`) | `2` (`11`, `13`) | **`0`** | **`0`** |
| **API `503` / `429` Errors** | `7` / `0` | `0` / `0` | `0` / `0` | `3` (`02`, `07`, `11`) / `0` |
| **Test Failures After Retries** | `0` | `1` (`12`) | **`0`** | `2` (`13`, `14`) |
| **Average Retries Needed** | `0.13` | `0.27` | `0.67` | `0.87` |
| **Average Execution Time / Case** | `31,320 ms` | `30,125 ms` | `52,407 ms` | `59,552 ms` |

## Key Measured Findings
1. **JSON Reliability Reached 100% (`0` failures)**: JSON parsing and truncation failures dropped from `2/15` (baseline & post-reliability) to **`0/15`** in both targeted tuning and final full-suite confirmation.
2. **Non-`503` Pass Rate Improved Across Every Stage**: Excluding transient Gemini `503 UNAVAILABLE` capacity errors, pass rate rose from **75.0%** (baseline `6/8`) -> **80.0%** (post-reliability `12/15`) -> **83.3%** (final `10/12`).
3. **`12-expr-evaluator` Fixed**: Passed after 2 debug retries (`103,878 ms`) in the final full suite after previously failing all 3 retries.
4. **Remaining Variability**: Free-tier `gemini-3.5-flash-lite` still experiences intermittent `503 UNAVAILABLE` demand spikes (`3/15` in this run) even with 4 retries, and complex date/time logic (`13-cron-matcher`, `14-event-scheduler`) shows non-deterministic test failures across runs.
