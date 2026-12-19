# VELQON Historical Benchmark Comparison (`gemini-3.5-flash-lite`, `k=1`)

## Full-Suite Progression (`N=15`)

| Metric | 1. Original Baseline | 2. Post-Reliability Rerun | 3. Previous Full Confirmation | 4. Final Post-Fixes (`N=15`) |
|---|---:|---:|---:|---:|
| **First-Attempt Pass Rate** | 33.3% (5/15) | 73.3% (11/15) | 40.0% (6/15) | **60.0% (9/15)** |
| **Final `pass@1` Rate** | 40.0% (6/15) | 80.0% (12/15) | 66.7% (10/15) | **80.0% (12/15)** |
| **Pass Rate Excl. `503` Errors** | 75.0% (6/8) | 80.0% (12/15) | 83.3% (10/12) | **92.3% (12/13)** |
| **EASY (`01`–`05`)** | 60.0% (3/5) | 100.0% (5/5) | 80.0% (4/5) | **80.0% (4/5)** |
| **MEDIUM (`06`–`10`)** | 20.0% (1/5) | 100.0% (5/5) | 80.0% (4/5) | **80.0% (4/5)** |
| **HARD (`11`–`15`)** | 40.0% (2/5) | 40.0% (2/5) | 40.0% (2/5) | **80.0% (4/5)** |
| **JSON Parsing / Truncation Errors** | 2 (`05`, `08`) | 2 (`11`, `13`) | 0 | **1 (`10`)** |
| **API `503` / `429` Benchmark Failures** | 7 / 0 | 0 / 0 | 3 / 0 | **2 (`03`, `14`) / 0** |
| **Test Failures After Retries** | 0 | 1 (`12`) | 2 (`13`, `14`) | **0** |
| **Average Debug Retries** | 0.13 | 0.27 | 0.87 | **0.33** |
| **Average Execution Time / Case** | 31,320 ms | 30,125 ms | 59,552 ms | **88,005 ms** |

## Separate Targeted Runs (Not Combined with Full-Suite Score)

- **Latest targeted `13-cron-matcher` (`N=1`)**: `100% (1/1)` after `3` debug retries (`143,190 ms`).
- **Latest targeted `14-event-scheduler` (`N=1`)**: `100% (1/1)` on first attempt (`46,019 ms`).

## Key Takeaways

1. **HARD category doubled from 40% (`2/5`) to 80% (`4/5`)** in the full 15-benchmark suite, with `11-lru-cache`, `12-expr-evaluator`, `13-cron-matcher`, and `15-rate-limiter` all passing.
2. **Zero genuine generated-code or test failures after debug retries (`0/15`)**: Every benchmark that generated valid JSON and did not hit a Gemini `503` capacity error (`12/12`) passed Maven compilation and JUnit tests.
3. **Pass rate excluding transient `503` errors reached 92.3% (`12/13`)**, up from `75.0%` -> `80.0%` -> `83.3%`.
4. **Remaining gap is external provider capacity & rare LLM JSON syntax**: `2` failures from Gemini `503 UNAVAILABLE` (`03`, `14`) and `1` failure from unescaped/malformed JSON (`10`).
