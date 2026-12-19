# VELQON Baseline Evaluation Report (`gemini-3.5-flash-lite`)

- **Model**: `gemini-3.5-flash-lite` (`LLM_PROVIDER=gemini`, `DEMO_MODE=false`)
- **Total Benchmarks (`N`)**: 15 (`k = 1`, `maxDebugRetries = 3`)
- **First-Attempt Pass Rate**: **33.3%** (`5 / 15`)
- **Pass Rate After Retries (`pass@1`)**: **40.0%** (`6 / 15`)
- **Pass Rate Excluding Transient `503` API Errors**: **75.0%** (`6 / 8`)
- **Average Retries Needed**: `0.13`
- **Average Line Coverage (JaCoCo)**: `0.0%` *(generated `pom.xml` files did not include `jacoco-maven-plugin`)*

## Summary Metrics

| Metric | Value |
|---|---|
| Total Benchmarks | 15 |
| Passed (First Attempt) | 5 (33.3%) |
| Passed (After Debug Retries) | 6 (40.0%) |
| Genuine LLM Format / Truncation Failures | 2 (`05-stack-queue`, `08-bank-account`) |
| Transient Gemini API `503 UNAVAILABLE` Errors | 7 (`04`, `06`, `07`, `10`, `13`, `14`, `15`) |
| Avg Analyze / Generate / Test / Debug (ms) | 7,084 / 7,223 / 1,966 / 9,540 |

## Individual Benchmark Results

| ID | Difficulty | First Attempt | After Retries | Retries | Total (ms) | Outcome / Failure Category |
|---|---|---|---|---|---|---|
| `01-calculator` | EASY | No | **Yes** | 2 | 207,837 | Passed after 2 debug retries |
| `02-palindrome` | EASY | **Yes** | **Yes** | 0 | 21,577 | Passed |
| `03-temperature-converter` | EASY | **Yes** | **Yes** | 0 | 41,133 | Passed |
| `04-password-validator` | EASY | No | No | 0 | 22,143 | API Error (`503 UNAVAILABLE`) |
| `05-stack-queue` | EASY | No | No | 0 | 3,025 | JSON Format Error (`Unexpected '['`) |
| `06-shopping-cart` | MEDIUM | No | No | 0 | 5,423 | API Error (`503 UNAVAILABLE`) |
| `07-todo-manager` | MEDIUM | No | No | 0 | 25,310 | API Error (`503 UNAVAILABLE`) |
| `08-bank-account` | MEDIUM | No | No | 0 | 13,550 | JSON Truncation (`Unexpected end-of-input`) |
| `09-url-shortener` | MEDIUM | **Yes** | **Yes** | 0 | 26,146 | Passed |
| `10-inventory-tracker` | MEDIUM | No | No | 0 | 14,574 | API Error (`503 UNAVAILABLE`) |
| `11-lru-cache` | HARD | **Yes** | **Yes** | 0 | 20,462 | Passed |
| `12-expr-evaluator` | HARD | **Yes** | **Yes** | 0 | 26,169 | Passed |
| `13-cron-matcher` | HARD | No | No | 0 | 3,553 | API Error (`503 UNAVAILABLE`) |
| `14-event-scheduler` | HARD | No | No | 0 | 17,286 | API Error (`503 UNAVAILABLE`) |
| `15-rate-limiter` | HARD | No | No | 0 | 21,606 | API Error (`503 UNAVAILABLE`) |
