package com.velqon.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.config.VelqonProperties;
import com.velqon.llm.LlmClient;
import com.velqon.llm.Prompts;
import com.velqon.llm.ResponseValidator;
import com.velqon.llm.TargetedDebugHelper;
import com.velqon.model.GeneratedFile;
import com.velqon.sandbox.SandboxRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

@Service
public class EvaluationService {

    private final Prompts prompts;
    private final LlmClient llmClient;
    private final ResponseValidator responseValidator;
    private final TargetedDebugHelper targetedDebugHelper;
    private final SandboxRunner sandboxRunner;
    private final VelqonProperties properties;
    private final ObjectMapper objectMapper;

    public EvaluationService(
            Prompts prompts,
            LlmClient llmClient,
            ResponseValidator responseValidator,
            TargetedDebugHelper targetedDebugHelper,
            SandboxRunner sandboxRunner,
            VelqonProperties properties,
            ObjectMapper objectMapper
    ) {
        this.prompts = prompts;
        this.llmClient = llmClient;
        this.responseValidator = responseValidator;
        this.targetedDebugHelper = targetedDebugHelper;
        this.sandboxRunner = sandboxRunner;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public List<BenchmarkCase> loadBenchmarks(int limit) {
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath*:benchmarks/*.json");
            Arrays.sort(resources, Comparator.comparing(r -> r.getFilename() == null ? "" : r.getFilename()));

            List<BenchmarkCase> cases = new ArrayList<>();
            for (Resource resource : resources) {
                if (cases.size() >= limit) {
                    break;
                }
                cases.add(objectMapper.readValue(resource.getInputStream(), BenchmarkCase.class));
            }
            return cases;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load benchmark files: " + e.getMessage(), e);
        }
    }

    public EvaluationReport runEvaluation(List<BenchmarkCase> cases, int k) {
        int safeK = Math.max(1, k);
        List<BenchmarkResult> results = new ArrayList<>();

        for (BenchmarkCase bc : cases) {
            for (int attempt = 1; attempt <= safeK; attempt++) {
                results.add(runSingle(bc, attempt));
            }
        }

        int totalRuns = results.size();
        double firstAttemptRate = totalRuns == 0 ? 0.0 :
                results.stream().filter(BenchmarkResult::firstAttemptPassed).count() / (double) totalRuns;
        double afterRetryRate = totalRuns == 0 ? 0.0 :
                results.stream().filter(BenchmarkResult::passedAfterRetries).count() / (double) totalRuns;

        Map<String, Boolean> anyPassedById = new HashMap<>();
        for (BenchmarkResult r : results) {
            anyPassedById.merge(r.id(), r.passedAfterRetries(), Boolean::logicalOr);
        }
        double passAtK = cases.isEmpty() ? 0.0 :
                anyPassedById.values().stream().filter(Boolean::booleanValue).count() / (double) cases.size();

        double avgRetries = results.stream().mapToInt(BenchmarkResult::retriesUsed).average().orElse(0.0);
        double avgCoverage = results.stream().mapToDouble(BenchmarkResult::coveragePercent).average().orElse(0.0);
        double avgAnalyze = results.stream().mapToLong(BenchmarkResult::analyzeMs).average().orElse(0.0);
        double avgGenerate = results.stream().mapToLong(BenchmarkResult::generateMs).average().orElse(0.0);
        double avgTest = results.stream().mapToLong(BenchmarkResult::testMs).average().orElse(0.0);
        double avgDebug = results.stream().mapToLong(BenchmarkResult::debugMs).average().orElse(0.0);

        return new EvaluationReport(
                cases.size(), safeK, firstAttemptRate, afterRetryRate, passAtK,
                avgRetries, avgCoverage, avgAnalyze, avgGenerate, avgTest, avgDebug, results
        );
    }

    private BenchmarkResult runSingle(BenchmarkCase bc, int attempt) {
        long totalStart = System.currentTimeMillis();
        long analyzeMs = 0, generateMs = 0, testMs = 0, debugMs = 0;
        boolean firstPassed = false;
        boolean finalPassed = false;
        int retries = 0;
        double coverage = 0.0;
        String failureReason = "";

        String sandboxId = ("eval-" + bc.id() + "-" + attempt).replaceAll("[^a-zA-Z0-9_-]", "_");

        try {
            long t0 = System.currentTimeMillis();
            String analysisRaw = llmClient.complete(prompts.analyzePrompt(bc.requirement()));
            JsonNode analysisNode = responseValidator.validateAnalysis(analysisRaw);
            analyzeMs = System.currentTimeMillis() - t0;

            long t1 = System.currentTimeMillis();
            String genRaw = llmClient.complete(prompts.generatePrompt(bc.requirement(), analysisNode.toPrettyString()));
            ResponseValidator.GeneratedBundle bundle = responseValidator.validateGeneratedFiles(genRaw);
            generateMs = System.currentTimeMillis() - t1;

            long t2 = System.currentTimeMillis();
            SandboxRunner.RunResult initialResult = sandboxRunner.runTests(sandboxId, bundle.files(), bundle.testCommand());
            testMs = System.currentTimeMillis() - t2;

            firstPassed = initialResult.passed();
            finalPassed = initialResult.passed();
            String lastOutput = initialResult.output();
            List<GeneratedFile> currentFiles = bundle.files();
            String currentCmd = bundle.testCommand();

            long debugStart = System.currentTimeMillis();
            int maxRetries = properties.getPipeline().getMaxDebugRetries();
            while (!finalPassed && retries < maxRetries) {
                retries++;
                List<GeneratedFile> failingSubset = targetedDebugHelper.selectFailingFiles(currentFiles, lastOutput);
                String trimmedOutput = targetedDebugHelper.trimMavenNoise(lastOutput);
                String debugRaw = llmClient.complete(prompts.debugPrompt(bc.requirement(), failingSubset, trimmedOutput));
                ResponseValidator.GeneratedBundle fixed = responseValidator.validateGeneratedFiles(debugRaw);
                List<GeneratedFile> mergedFiles = targetedDebugHelper.mergeFiles(currentFiles, fixed.files());
                SandboxRunner.RunResult retryResult = sandboxRunner.runTests(sandboxId, mergedFiles, fixed.testCommand());
                currentFiles = mergedFiles;
                currentCmd = fixed.testCommand();
                lastOutput = retryResult.output();
                finalPassed = retryResult.passed();
            }
            debugMs = System.currentTimeMillis() - debugStart;

            if (!finalPassed) {
                failureReason = "Tests failed after " + retries + " retries";
            }
            coverage = parseJacocoLineCoverage(sandboxRunner.resolveProjectDir(sandboxId));
        } catch (Exception e) {
            failureReason = e.getMessage();
        } finally {
            sandboxRunner.cleanupProjectDir(sandboxId);
        }

        long totalMs = System.currentTimeMillis() - totalStart;
        return new BenchmarkResult(
                bc.id(), bc.difficulty(), bc.name(), attempt,
                firstPassed, finalPassed, retries, coverage,
                analyzeMs, generateMs, testMs, debugMs, totalMs, failureReason
        );
    }

    public double parseJacocoLineCoverage(Path projectDir) {
        Path csv = projectDir.resolve("target/site/jacoco/jacoco.csv");
        if (!Files.exists(csv)) {
            return 0.0;
        }
        try {
            List<String> lines = Files.readAllLines(csv);
            long missed = 0;
            long covered = 0;
            for (int i = 1; i < lines.size(); i++) {
                String[] cols = lines.get(i).split(",");
                if (cols.length >= 9) {
                    missed += Long.parseLong(cols[7].trim());
                    covered += Long.parseLong(cols[8].trim());
                }
            }
            long total = missed + covered;
            return total == 0 ? 0.0 : (covered * 100.0) / total;
        } catch (Exception e) {
            return 0.0;
        }
    }
}
