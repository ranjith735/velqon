package com.velqon.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.config.VelqonProperties;
import com.velqon.llm.LlmClient;
import com.velqon.llm.Prompts;
import com.velqon.llm.ResponseValidator;
import com.velqon.llm.TargetedDebugHelper;
import com.velqon.model.GeneratedFile;
import com.velqon.sandbox.SandboxRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class EvaluationServiceTest {

    @TempDir
    Path tempRoot;

    private VelqonProperties properties;
    private Prompts prompts;
    private ResponseValidator validator;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new VelqonProperties();
        properties.getSandbox().setRootDir(tempRoot.toString());
        properties.getPipeline().setMaxDebugRetries(2);
        prompts = new Prompts();
        objectMapper = new ObjectMapper();
        validator = new ResponseValidator(objectMapper);
    }

    @Test
    void loadBenchmarks_loadsAll15IncreasingDifficultyCases() {
        EvaluationService service = new EvaluationService(
                prompts, p -> "{}", validator, new TargetedDebugHelper(), new SandboxRunner(properties), properties, objectMapper
        );
        List<BenchmarkCase> cases = service.loadBenchmarks(15);
        assertEquals(15, cases.size());
        assertEquals("EASY", cases.get(0).difficulty());
        assertEquals("MEDIUM", cases.get(5).difficulty());
        assertEquals("HARD", cases.get(10).difficulty());
        assertTrue(cases.stream().allMatch(c -> c.expectedBehavior() != null && !c.expectedBehavior().isBlank()));
    }

    @Test
    void runEvaluation_computesPassAtKRetriesCoverageCsvAndMarkdown() throws Exception {
        LlmClient fakeLlm = prompt -> {
            if (prompt.contains("software architect")) {
                return "{\"summary\":\"ok\",\"plan\":[\"step1\"]}";
            }
            return "{\"testCommand\":\"mvn test\",\"files\":[{\"path\":\"pom.xml\",\"content\":\"<project/>\"}]}";
        };

        AtomicInteger runCount = new AtomicInteger(0);
        SandboxRunner fakeSandbox = new SandboxRunner(properties) {
            @Override
            public RunResult runTests(String projectId, List<GeneratedFile> files, String command) {
                int call = runCount.incrementAndGet();
                // Attempt 1 passes immediately; Attempt 2 fails initial then passes on retry
                boolean passed = (call == 1) || (call >= 3);
                try {
                    Path jacocoDir = resolveProjectDir(projectId).resolve("target/site/jacoco");
                    Files.createDirectories(jacocoDir);
                    Files.writeString(jacocoDir.resolve("jacoco.csv"),
                            "GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED,COMPLEXITY_MISSED,COMPLEXITY_COVERED,METHOD_MISSED,METHOD_COVERED\n"
                                    + "g,p,C,0,10,0,0,2,8,0,1,0,1\n");
                } catch (Exception ignored) {}
                return new RunResult(passed, passed ? 0 : 1, passed ? "OK" : "FAIL", 15);
            }
        };

        EvaluationService service = new EvaluationService(
                prompts, fakeLlm, validator, new TargetedDebugHelper(), fakeSandbox, properties, objectMapper
        );

        List<BenchmarkCase> subset = service.loadBenchmarks(1);
        EvaluationReport report = service.runEvaluation(subset, 2);

        assertEquals(1, report.totalBenchmarks());
        assertEquals(2, report.k());
        assertEquals(0.5, report.firstAttemptPassRate(), 0.01);
        assertEquals(1.0, report.passRateAfterRetries(), 0.01);
        assertEquals(1.0, report.passAtK(), 0.01);
        assertEquals(0.5, report.avgRetriesNeeded(), 0.01);
        assertEquals(80.0, report.avgCoveragePercent(), 0.01);

        String csv = report.toCsv();
        assertTrue(csv.startsWith("id,difficulty,name,attempt,first_attempt_passed,passed_after_retries"));
        assertTrue(csv.contains("01-calculator"));

        String md = report.toMarkdownSummary();
        assertTrue(md.contains("First-Attempt Pass Rate"));
        assertTrue(md.contains("pass@2"));
    }
}
