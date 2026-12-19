package com.velqon.evaluation;

public record BenchmarkCase(
        String id,
        String difficulty,
        String name,
        String requirement,
        String expectedBehavior
) {}
