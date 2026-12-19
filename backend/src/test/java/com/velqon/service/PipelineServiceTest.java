package com.velqon.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.agent.AgentRouter;
import com.velqon.config.VelqonProperties;
import com.velqon.llm.LlmClient;
import com.velqon.llm.Prompts;
import com.velqon.llm.ResponseValidator;
import com.velqon.llm.TargetedDebugHelper;
import com.velqon.model.GeneratedFile;
import com.velqon.model.Project;
import com.velqon.model.ProjectStatus;
import com.velqon.model.SolutionCandidate;
import com.velqon.model.UserDocument;
import com.velqon.repository.ProjectRepository;
import com.velqon.sandbox.SandboxRunner;
import com.velqon.security.SecurityScanner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PipelineServiceTest {

    @Mock
    private ProjectRepository projectRepository;

    @Mock
    private ContextStoreService contextStore;

    private VelqonProperties properties;
    private Prompts prompts;
    private ResponseValidator validator;

    @BeforeEach
    void setUp() {
        properties = new VelqonProperties();
        properties.getPipeline().setMaxDebugRetries(3);
        prompts = new Prompts();
        validator = new ResponseValidator(new ObjectMapper());
    }

    @Test
    void debug_retriesUntilTestsPassAndLogsPromptsAndRuns() {
        Project project = new Project();
        project.setId("p1");
        project.setRequirement("Shopping cart");
        project.setFiles(List.of(new GeneratedFile("src/Cart.java", "broken")));
        project.setLastTestOutput("AssertionError");
        project.setTestsPassed(false);
        project.setStatus(ProjectStatus.TESTS_FAILED);

        when(projectRepository.findById("p1")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        AtomicInteger llmCalls = new AtomicInteger(0);
        LlmClient fakeLlm = prompt -> {
            int call = llmCalls.incrementAndGet();
            return """
                    {
                      "testCommand": "mvn test",
                      "files": [
                        { "path": "src/Cart.java", "content": "attempt-%d" }
                      ]
                    }
                    """.formatted(call);
        };

        AtomicInteger sandboxCalls = new AtomicInteger(0);
        SandboxRunner fakeSandbox = new SandboxRunner(properties) {
            @Override
            public RunResult runTests(String projectId, List<GeneratedFile> files, String command) {
                int call = sandboxCalls.incrementAndGet();
                boolean passed = call >= 2;
                return new RunResult(passed, passed ? 0 : 1, passed ? "Tests passed" : "Still failing", 10);
            }
        };

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(fakeLlm), validator, new TargetedDebugHelper(), fakeSandbox, new SecurityScanner(), properties
        );

        Project result = service.debug("p1");
        assertTrue(result.isTestsPassed());
        assertEquals(ProjectStatus.TESTS_PASSED, result.getStatus());
        assertEquals(2, result.getDebugAttempts());
        assertEquals("attempt-2", result.getFiles().get(0).getContent());
        verify(contextStore, times(2)).savePromptLog(eq("p1"), anyString(), anyString(), any());
        verify(contextStore, times(2)).saveTestRun(eq("p1"), anyInt(), eq("mvn test"), any());
    }

    @Test
    void debug_stopsAfterMaxRetriesWhenTestsKeepFailing() {
        Project project = new Project();
        project.setId("p2");
        project.setRequirement("Shopping cart");
        project.setFiles(List.of(new GeneratedFile("src/Cart.java", "broken")));
        project.setLastTestOutput("Compile error");
        project.setTestsPassed(false);

        when(projectRepository.findById("p2")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        LlmClient fakeLlm = prompt -> """
                {
                  "testCommand": "mvn test",
                  "files": [{ "path": "src/Cart.java", "content": "still broken" }]
                }
                """;

        SandboxRunner fakeSandbox = new SandboxRunner(properties) {
            @Override
            public RunResult runTests(String projectId, List<GeneratedFile> files, String command) {
                return new RunResult(false, 1, "Compile error", 5);
            }
        };

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(fakeLlm), validator, new TargetedDebugHelper(), fakeSandbox, new SecurityScanner(), properties
        );

        Project result = service.debug("p2");
        assertFalse(result.isTestsPassed());
        assertEquals(ProjectStatus.TESTS_FAILED, result.getStatus());
        assertEquals(3, result.getDebugAttempts());
    }

    @Test
    void deploy_requiresReviewApprovalAndPassingTests() {
        Project project = new Project();
        project.setId("p3");
        project.setFiles(List.of(new GeneratedFile("pom.xml", "<project/>")));
        project.setTestsPassed(false);

        when(projectRepository.findById("p3")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(p -> "{}"), validator, new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        assertThrows(IllegalStateException.class, () -> service.deploy("p3", false));
        assertThrows(IllegalStateException.class, () -> service.deploy("p3", true));

        project.setTestsPassed(true);
        Project deployed = service.deploy("p3", true);
        assertTrue(deployed.isReviewApproved());
        assertEquals(ProjectStatus.DEPLOYED, deployed.getStatus());
        verify(contextStore).saveDeployment(eq("p3"), eq(true), anyString());
    }

    @Test
    void analyze_blocksWhenUserTokenLimitExceeded() {
        Project project = new Project();
        project.setId("p4");
        project.setUserId("u1");
        project.setRequirement("Shopping cart");

        UserDocument u1 = new UserDocument();
        u1.setId("u1");
        u1.setUsername("u1");
        when(projectRepository.findById("p4")).thenReturn(Optional.of(project));
        when(contextStore.findUserByUsername("u1")).thenReturn(Optional.of(u1));
        doThrow(new IllegalStateException("Token limit exceeded")).when(contextStore).checkTokenLimit("u1");

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(p -> "{}"), validator, new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("u1", null, List.of())
        );
        try {
            assertThrows(IllegalStateException.class, () -> service.analyze("p4"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void deploy_blocksWhenSecurityScanFails() {
        Project project = new Project();
        project.setId("p5");
        project.setFiles(List.of(new GeneratedFile("src/Bad.java", "new ProcessBuilder(\"sh\");")));
        project.setTestsPassed(true);

        when(projectRepository.findById("p5")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(p -> "{}"), validator, new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        assertThrows(IllegalStateException.class, () -> service.deploy("p5", true));
    }

    @Test
    void review_runsReviewerAgentAndPersistsReport() {
        Project project = new Project();
        project.setId("p6");
        project.setRequirement("Cart");
        project.setFiles(List.of(new GeneratedFile("src/Cart.java", "class Cart {}")));

        when(projectRepository.findById("p6")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        LlmClient fakeLlm = prompt -> "{\"approved\": true, \"summary\": \"Clean code\", \"issues\": []}";
        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(fakeLlm), validator, new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        Project reviewed = service.review("p6");
        assertTrue(reviewed.getAiReviewJson().contains("Clean code"));
        assertFalse(reviewed.isReviewApproved());
    }

    @Test
    void getStatus_blocksAccessFromDifferentUser() {
        Project project = new Project();
        project.setId("p7");
        project.setUserId("owner-1");

        UserDocument otherUser = new UserDocument();
        otherUser.setId("attacker-2");
        otherUser.setUsername("attacker");

        when(projectRepository.findById("p7")).thenReturn(Optional.of(project));
        when(contextStore.findUserByUsername("attacker")).thenReturn(Optional.of(otherUser));

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(p -> "{}"), validator, new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("attacker", null, List.of())
        );
        try {
            assertThrows(IllegalArgumentException.class, () -> service.getStatus("p7"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void executeSolution_isolatesSandboxComputesScoresAndRecommendsBest() {
        Project project = new Project();
        project.setId("p8");
        project.setRequirement("Cart");
        project.setAnalysisJson("{\"summary\":\"Cart\",\"plan\":[\"1\"]}");

        SolutionCandidate solA = new SolutionCandidate();
        solA.setSolutionId("sol-a");
        solA.setStrategy("BALANCED");
        solA.setLabel("Solution A");
        project.setSolutions(List.of(solA));

        when(projectRepository.findById("p8")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        LlmClient fakeLlm = prompt -> {
            if (prompt.contains("\"files\"")) {
                return "{\"testCommand\":\"mvn test\",\"files\":[{\"path\":\"src/Cart.java\",\"content\":\"class Cart {}\"}]}";
            }
            if (prompt.contains("\"markdown\"")) {
                return "{\"markdown\":\"# Docs\"}";
            }
            return "{\"approved\":true,\"summary\":\"Good\",\"issues\":[],\"codeQualityScore\":9,\"architectureScore\":8,\"maintainabilityScore\":9}";
        };

        AtomicReference<String> sandboxProjectId = new AtomicReference<>();
        SandboxRunner fakeSandbox = new SandboxRunner(properties) {
            @Override
            public RunResult runTests(String projectId, List<GeneratedFile> files, String command) {
                sandboxProjectId.set(projectId);
                return new RunResult(true, 0, "OK", 25);
            }
        };

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(fakeLlm), validator, new TargetedDebugHelper(), fakeSandbox, new SecurityScanner(), properties
        );

        Project updated = service.executeSolution("p8", "sol-a", (s, m) -> {});
        assertEquals("p8-sol-a", sandboxProjectId.get());
        assertEquals("COMPLETED", updated.getSolutions().get(0).getStatus());
        assertEquals(9, updated.getSolutions().get(0).getCodeQualityScore());
        assertEquals("sol-a", updated.getRecommendedSolutionId());

        // Deployment must still require explicit approval and AI review
        Project selected = service.selectSolution("p8", "sol-a");
        assertFalse(selected.isReviewApproved());
        assertThrows(IllegalStateException.class, () -> service.deploy("p8", false));
        Project deployed = service.deploy("p8", true);
        assertEquals(ProjectStatus.DEPLOYED, deployed.getStatus());

        byte[] zip = service.downloadSolutionZip("p8", "sol-a");
        assertTrue(zip.length > 0);
    }

    @Test
    void findProject_and_listAll_enforceStrictCrossUserOwnership() {
        UserDocument alice = new UserDocument();
        alice.setId("u-alice");
        alice.setUsername("alice");
        UserDocument bob = new UserDocument();
        bob.setId("u-bob");
        bob.setUsername("bob");

        Project bobProject = new Project();
        bobProject.setId("p-bob");
        bobProject.setUserId("u-bob");

        Project unownedProject = new Project();
        unownedProject.setId("p-unowned");
        unownedProject.setUserId(null);

        when(projectRepository.findById("p-bob")).thenReturn(Optional.of(bobProject));
        when(projectRepository.findById("p-unowned")).thenReturn(Optional.of(unownedProject));
        when(contextStore.findUserByUsername("alice")).thenReturn(Optional.of(alice));
        when(contextStore.findUserByUsername("ghost")).thenReturn(Optional.empty());
        when(projectRepository.findByUserIdOrderByUpdatedAtDesc("u-alice")).thenReturn(List.of());

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(p -> "{}"), validator,
                new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("alice", null, List.of())
        );
        try {
            assertThrows(IllegalArgumentException.class, () -> service.getStatus("p-bob"));
            assertThrows(IllegalArgumentException.class, () -> service.getStatus("p-unowned"));
            assertTrue(service.listAll().isEmpty());

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("ghost", null, List.of())
            );
            assertTrue(service.listAll().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> service.getStatus("p-bob"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void deploy_isIdempotentWhenAlreadyDeployed() {
        Project project = new Project();
        project.setId("p-dep");
        project.setStatus(ProjectStatus.DEPLOYED);
        project.setDeploymentSummary("Already deployed");
        project.setTestsPassed(true);
        project.setSecurityScanPassed(true);
        project.setReviewApproved(true);

        when(projectRepository.findById("p-dep")).thenReturn(Optional.of(project));

        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(p -> "{}"), validator,
                new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        Project result = service.deploy("p-dep", true);
        assertEquals(ProjectStatus.DEPLOYED, result.getStatus());
        verify(contextStore, never()).saveDeployment(anyString(), anyBoolean(), anyString());
    }

    @Test
    void generateDocs_preservesTestsFailedWhenTestsDidNotPass() {
        Project project = new Project();
        project.setId("p-docs-fail");
        project.setRequirement("Task app");
        project.setFiles(List.of(new GeneratedFile("src/App.java", "class App {}")));
        project.setTestsPassed(false);
        project.setStatus(ProjectStatus.TESTS_FAILED);

        when(projectRepository.findById("p-docs-fail")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        LlmClient fakeLlm = p -> "{\"markdown\":\"# Documentation\"}";
        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(fakeLlm), validator,
                new TargetedDebugHelper(), new SandboxRunner(properties), new SecurityScanner(), properties
        );

        Project res = service.generateDocs("p-docs-fail");
        assertEquals(ProjectStatus.TESTS_FAILED, res.getStatus());
    }

    @Test
    void debug_selfHealsTargetedFileRecordsHistoryAndUpdatesQualityGate() {
        Project project = new Project();
        project.setId("p-heal");
        project.setRequirement("Task API");
        project.setFiles(List.of(
                new GeneratedFile("src/main/java/App.java", "class App { int add(int a, int b) { return a - b; } }"),
                new GeneratedFile("README.md", "# Docs")
        ));
        project.setTestsPassed(false);
        project.setLastTestOutput("[ERROR] AppTest.testAdd expected: <5> but was: <1>");

        when(projectRepository.findById("p-heal")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        SandboxRunner mockSandbox = mock(SandboxRunner.class);
        when(mockSandbox.runTests(eq("p-heal"), anyList(), anyString()))
                .thenReturn(new SandboxRunner.RunResult(true, 0, "Tests run: 2, Failures: 0", 120L, ""));

        LlmClient fixLlm = p -> "{\"testCommand\":\"mvn test\",\"files\":[{\"path\":\"src/main/java/App.java\",\"content\":\"class App { int add(int a, int b) { return a + b; } }\"}]}";
        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(fixLlm), validator,
                new TargetedDebugHelper(), mockSandbox, new SecurityScanner(), properties
        );

        List<String> phases = new java.util.ArrayList<>();
        Project healed = service.debug("p-heal", (phase, msg) -> phases.add(phase));

        assertTrue(healed.isTestsPassed());
        assertEquals(ProjectStatus.TESTS_PASSED, healed.getStatus());
        assertEquals(1, healed.getDebugAttempts());
        assertEquals(1, healed.getExecutionContext().getRepairHistory().size());
        assertEquals("DEBUGGER", healed.getExecutionContext().getRepairHistory().get(0).agentRole());
        assertTrue(healed.getExecutionContext().getRepairHistory().get(0).passed());
        assertEquals("PASSED", healed.getQualityGate().getBackendBuild());
        assertEquals("PASSED", healed.getQualityGate().getBackendTests());
        assertTrue(healed.getFiles().stream().anyMatch(f -> "README.md".equals(f.getPath())));
        assertTrue(phases.contains("DEBUGGING"));
        assertTrue(phases.contains("RETESTING"));
        assertTrue(phases.contains("REPAIR_RESOLVED"));
    }

    @Test
    void debug_stopsSafelyWhenDebuggerProducesNoMaterialChanges() {
        Project project = new Project();
        project.setId("p-noop");
        project.setRequirement("Task API");
        project.setFiles(List.of(new GeneratedFile("src/main/java/App.java", "class App {}")));
        project.setTestsPassed(false);
        project.setLastTestOutput("[ERROR] Compilation failure");

        when(projectRepository.findById("p-noop")).thenReturn(Optional.of(project));
        when(projectRepository.save(any(Project.class))).thenAnswer(inv -> inv.getArgument(0));

        SandboxRunner mockSandbox = mock(SandboxRunner.class);
        LlmClient noopLlm = p -> "{\"testCommand\":\"mvn test\",\"files\":[{\"path\":\"src/main/java/App.java\",\"content\":\"class App {}\"}]}";
        PipelineService service = new PipelineService(
                projectRepository, contextStore, prompts, new AgentRouter(noopLlm), validator,
                new TargetedDebugHelper(), mockSandbox, new SecurityScanner(), properties
        );

        List<String> phases = new java.util.ArrayList<>();
        Project result = service.debug("p-noop", (phase, msg) -> phases.add(phase));

        assertFalse(result.isTestsPassed());
        assertEquals(1, result.getDebugAttempts());
        assertTrue(phases.contains("REPAIR_FAILED"));
        verify(mockSandbox, never()).runTests(anyString(), anyList(), anyString());
    }
}
