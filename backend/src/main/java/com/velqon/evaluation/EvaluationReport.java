package com.velqon.evaluation;

import java.util.List;
import java.util.Locale;

public record EvaluationReport(
        int totalBenchmarks,
        int k,
        double firstAttemptPassRate,
        double passRateAfterRetries,
        double passAtK,
        double avgRetriesNeeded,
        double avgCoveragePercent,
        double avgAnalyzeMs,
        double avgGenerateMs,
        double avgTestMs,
        double avgDebugMs,
        List<BenchmarkResult> results
) {

    public String toCsv() {
        StringBuilder sb = new StringBuilder();
        sb.append("id,difficulty,name,attempt,first_attempt_passed,passed_after_retries,retries_used,coverage_percent,analyze_ms,generate_ms,test_ms,debug_ms,total_ms,failure_reason\n");
        for (BenchmarkResult r : results) {
            sb.append(escapeCsv(r.id())).append(',')
              .append(escapeCsv(r.difficulty())).append(',')
              .append(escapeCsv(r.name())).append(',')
              .append(r.attempt()).append(',')
              .append(r.firstAttemptPassed()).append(',')
              .append(r.passedAfterRetries()).append(',')
              .append(r.retriesUsed()).append(',')
              .append(String.format(Locale.US, "%.2f", r.coveragePercent())).append(',')
              .append(r.analyzeMs()).append(',')
              .append(r.generateMs()).append(',')
              .append(r.testMs()).append(',')
              .append(r.debugMs()).append(',')
              .append(r.totalMs()).append(',')
              .append(escapeCsv(r.failureReason() == null ? "" : r.failureReason()))
              .append('\n');
        }
        return sb.toString();
    }

    public String toMarkdownSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("### VELQON Evaluation Summary (N=").append(totalBenchmarks).append(", k=").append(k).append(")\n\n");
        sb.append("| Metric | Value |\n");
        sb.append("|---|---|\n");
        sb.append(String.format(Locale.US, "| First-Attempt Pass Rate | %.1f%% |\n", firstAttemptPassRate * 100));
        sb.append(String.format(Locale.US, "| Pass Rate After Retries | %.1f%% |\n", passRateAfterRetries * 100));
        sb.append(String.format(Locale.US, "| pass@%d | %.1f%% |\n", k, passAtK * 100));
        sb.append(String.format(Locale.US, "| Avg Retries Needed | %.2f |\n", avgRetriesNeeded));
        sb.append(String.format(Locale.US, "| Avg Line Coverage (JaCoCo) | %.1f%% |\n", avgCoveragePercent));
        sb.append(String.format(Locale.US, "| Avg Analyze / Generate / Test / Debug (ms) | %.0f / %.0f / %.0f / %.0f |\n",
                avgAnalyzeMs, avgGenerateMs, avgTestMs, avgDebugMs));
        return sb.toString();
    }

    private String escapeCsv(String val) {
        if (val.contains(",") || val.contains("\"") || val.contains("\n")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }
}
