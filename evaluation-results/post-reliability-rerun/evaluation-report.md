# VELQON Post-Reliability Evaluation Report (`gemini-3.5-flash-lite`)

- **Model**: `gemini-3.5-flash-lite` (`LLM_PROVIDER=gemini`, `DEMO_MODE=false`)
- **Total Benchmarks (`N`)**: 15 (`k = 1`, `maxDebugRetries = 3`, `GEMINI_MAX_TOKENS = 8192`, `GEMINI_MAX_RETRIES = 4`)
- **First-Attempt Pass Rate**: **73.3%** (`11 / 15`)
- **Final Pass Rate (`pass@1`)**: **80.0%** (`12 / 15`)
- **Pass Rate Excluding Transient `503` API Errors**: **80.0%** (`12 / 15`, `0` transient `503` failures)
- **Average Retries Needed**: `0.27`
- **Average Total Time per Benchmark**: `30,125 ms`
- **Average Line Coverage (JaCoCo)**: `0.0%` *(Note: `EvaluationService` runs `mvn test` directly from the benchmark prompt's `pom.xml`, which does not include `jacoco-maven-plugin`; JaCoCo injection is in `PipelineService.executeSolution`.)*

## Individual Benchmark Results

| ID | Difficulty | First Attempt | After Retries | Retries | Total (ms) | Outcome / Failure Category |
|---|---|---|---|---|---|---|
| `01-calculator` | EASY | **Yes** | **Yes** | 0 | 21,428 | Passed |
| `02-palindrome` | EASY | No | **Yes** | 1 | 32,889 | Passed after 1 debug retry |
| `03-temperature-converter` | EASY | **Yes** | **Yes** | 0 | 21,145 | Passed |
| `04-password-validator` | EASY | **Yes** | **Yes** | 0 | 30,515 | Passed |
| `05-stack-queue` | EASY | **Yes** | **Yes** | 0 | 18,005 | Passed |
| `06-shopping-cart` | MEDIUM | **Yes** | **Yes** | 0 | 27,281 | Passed |
| `07-todo-manager` | MEDIUM | **Yes** | **Yes** | 0 | 17,262 | Passed |
| `08-bank-account` | MEDIUM | **Yes** | **Yes** | 0 | 31,008 | Passed |
| `09-url-shortener` | MEDIUM | **Yes** | **Yes** | 0 | 27,655 | Passed |
| `10-inventory-tracker` | MEDIUM | **Yes** | **Yes** | 0 | 55,669 | Passed |
| `11-lru-cache` | HARD | No | No | 0 | 12,283 | JSON Format Error (`Unexpected '['`) |
| `12-expr-evaluator` | HARD | No | No | 3 | 88,545 | Tests failed after 3 retries |
| `13-cron-matcher` | HARD | No | No | 0 | 11,261 | JSON Format Error (`Unexpected '['`) |
| `14-event-scheduler` | HARD | **Yes** | **Yes** | 0 | 40,061 | Passed |
| `15-rate-limiter` | HARD | **Yes** | **Yes** | 0 | 16,872 | Passed |
