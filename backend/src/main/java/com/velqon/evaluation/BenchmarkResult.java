package com.velqon.evaluation;

public record BenchmarkResult(
        String id,
        String difficulty,
        String name,
        int attempt,
        boolean firstAttemptPassed,
        boolean passedAfterRetries,
        int retriesUsed,
        double coveragePercent,
        long analyzeMs,
        long generateMs,
        long testMs,
        long debugMs,
        long totalMs,
        String failureReason
) {}
