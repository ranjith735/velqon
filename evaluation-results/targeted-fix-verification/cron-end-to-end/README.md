# End-to-End Verification — `13-cron-matcher`

- **Date**: 2026-12-08
- **Endpoint**: `POST /api/evaluate?k=1&ids=13-cron-matcher`
- **Configuration**: `k=1`, `DEMO_MODE=false`, `GEMINI_MODEL=gemini-3.5-flash-lite`
- **Container Status**: `velqon-backend-1` running (`Up`, port `8080`)

## Observed Pipeline Results

- **Analyze Phase**: Succeeded (`9,746 ms`)
- **Generate Phase**: Succeeded (`50,604 ms`)
- **Generated Maven Dependency Coordinates**: Valid — `org.junit.jupiter:junit-jupiter` (`5.11.4`, `<scope>test</scope>`)
- **Initial Test Run**: Failed (`4,248 ms`, `firstAttemptPassed: false`)
- **Debug Phase**: Succeeded after `3` retries (`78,589 ms`, `retriesUsed: 3`)
- **Final Maven Compilation & Test Results**:
  - `CronExpressionTest`: `5` run, `0` failures, `0` errors, `0` skipped
  - `CronMatcherTest`: `5` run, `0` failures, `0` errors, `0` skipped
  - **Total**: `10` tests run, `0` failures (`passedAfterRetries: true`)
- **Test Expectation Consistency**: Final generated tests in both `CronExpressionTest` and `CronMatcherTest` compiled and passed all assertions after debug retries.
- **Total Execution Time**: `143,190 ms` (`143.19 s`)
- **Gemini 429 / 503 Errors**:
  - `429` errors: `0`
  - `503` transient errors: `5` logged warnings (`attempt=1/5` and `attempt=2/5` in `GeminiLlmClient`), all automatically retried and recovered without failing the pipeline.
