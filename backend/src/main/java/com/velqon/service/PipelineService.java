package com.velqon.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.agent.AgentRole;
import com.velqon.agent.AgentRouter;
import com.velqon.config.VelqonProperties;
import com.velqon.llm.LlmClient;
import com.velqon.llm.ModelSelector;
import com.velqon.llm.Prompts;
import com.velqon.llm.ResponseValidator;
import com.velqon.llm.TargetedDebugHelper;
import com.velqon.model.ExecutionContext;
import com.velqon.model.GeneratedFile;
import com.velqon.model.Project;
import com.velqon.model.ProjectStatus;
import com.velqon.model.PromptLogDocument;
import com.velqon.model.QualityGateReport;
import com.velqon.model.SolutionCandidate;
import com.velqon.model.UserDocument;
import com.velqon.repository.ProjectRepository;
import com.velqon.sandbox.SandboxRunner;
import com.velqon.security.SecurityScanner;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class PipelineService {

    private final ProjectRepository projectRepository;
    private final ContextStoreService contextStore;
    private final Prompts prompts;
    private final AgentRouter agentRouter;
    private final ResponseValidator responseValidator;
    private final TargetedDebugHelper targetedDebugHelper;
    private final SandboxRunner sandboxRunner;
    private final SecurityScanner securityScanner;
    private final VelqonProperties properties;
    private final ProjectContextRetriever contextRetriever;
    private final ModelSelector modelSelector;
    private final DeliverableBuilder deliverableBuilder;

    public PipelineService(
            ProjectRepository projectRepository,
            ContextStoreService contextStore,
            Prompts prompts,
            AgentRouter agentRouter,
            ResponseValidator responseValidator,
            TargetedDebugHelper targetedDebugHelper,
            SandboxRunner sandboxRunner,
            SecurityScanner securityScanner,
            VelqonProperties properties
    ) {
        this(projectRepository, contextStore, prompts, agentRouter, responseValidator,
                targetedDebugHelper, sandboxRunner, securityScanner, properties,
                new ProjectContextRetriever(), new ModelSelector(properties), new DeliverableBuilder());
    }

    @Autowired
    public PipelineService(
            ProjectRepository projectRepository,
            ContextStoreService contextStore,
            Prompts prompts,
            AgentRouter agentRouter,
            ResponseValidator responseValidator,
            TargetedDebugHelper targetedDebugHelper,
            SandboxRunner sandboxRunner,
            SecurityScanner securityScanner,
            VelqonProperties properties,
            ProjectContextRetriever contextRetriever,
            ModelSelector modelSelector,
            DeliverableBuilder deliverableBuilder
    ) {
        this.projectRepository = projectRepository;
        this.contextStore = contextStore;
        this.prompts = prompts;
        this.agentRouter = agentRouter;
        this.responseValidator = responseValidator;
        this.targetedDebugHelper = targetedDebugHelper;
        this.sandboxRunner = sandboxRunner;
        this.securityScanner = securityScanner;
        this.properties = properties;
        this.contextRetriever = contextRetriever;
        this.modelSelector = modelSelector;
        this.deliverableBuilder = deliverableBuilder;
    }

    public Project create(String name, String requirement) {
        return create(name, requirement, null, null);
    }

    public Project create(String name, String requirement, String provider, String model) {
        if (requirement == null || requirement.isBlank()) {
            throw new IllegalArgumentException("Requirement must not be blank.");
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = (auth != null && auth.isAuthenticated()) ? auth.getName() : "default-student";
        UserDocument user = contextStore.ensureDefaultUser(username);
        Project project = new Project();
        project.setUserId(user.getId());
        project.setName((name == null || name.isBlank()) ? "velqon-project" : name.trim());
        project.setRequirement(requirement.trim());
        if (provider != null && !provider.isBlank()) {
            project.setPreferredProvider(provider.trim());
        }
        if (model != null && !model.isBlank()) {
            project.setPreferredModel(model.trim());
        }
        project.setStatus(ProjectStatus.CREATED);
        ensureExecutionContext(project);
        Project saved = projectRepository.save(project);
        contextStore.saveRequirement(saved.getId(), saved.getRequirement());
        return saved;
    }

    public List<Project> listAll() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return List.of();
        }
        return contextStore.findUserByUsername(auth.getName())
                .map(user -> projectRepository.findByUserIdOrderByUpdatedAtDesc(user.getId()))
                .orElse(List.of());
    }

    public Project getStatus(String projectId) {
        return findProject(projectId);
    }

    public List<PromptLogDocument> getPromptLogs(String projectId) {
        findProject(projectId);
        return contextStore.getPromptLogs(projectId);
    }

    public Project analyze(String projectId) {
        Project project = findProject(projectId);
        ExecutionContext ctx = ensureExecutionContext(project);
        String prompt = prompts.analyzePrompt(project.getRequirement());
        String raw = callAndLogLlm(project, AgentRole.ARCHITECT, "ANALYZE", prompt);
        JsonNode analysisNode = responseValidator.validateAnalysis(raw);

        String analysisPretty = analysisNode.toPrettyString();
        String planPretty = analysisNode.get("plan").toPrettyString();
        project.setAnalysisJson(analysisPretty);
        project.setPlanJson(planPretty);
        ctx.setParsedRequirementsJson(analysisPretty);
        populateTasksFromPlan(ctx, analysisNode.get("plan"));
        project.setStatus(ProjectStatus.ANALYZED);
        project.setUpdatedAt(Instant.now());

        contextStore.savePlan(project.getId(), analysisPretty, planPretty);
        return projectRepository.save(project);
    }

    public Project generate(String projectId) {
        Project project = findProject(projectId);
        if (project.getAnalysisJson() == null) {
            throw new IllegalStateException("Run analyze before generate.");
        }
        ExecutionContext ctx = ensureExecutionContext(project);
        String retrievedContext = contextRetriever.buildContextBlock(
                project.getFiles(), ctx.getRetrievedFiles(), properties.getPipeline().getMaxContextChars());
        // Reset stale build/test/security state before starting a fresh build
        project.setFiles(new ArrayList<>());
        project.setLastTestOutput(null);
        project.setTestsPassed(false);
        project.setTestExecutionStatus("NOT_RUN");
        project.setSecurityScanPassed(false);
        project.setSecurityScanStatus("NOT_SCANNED");
        project.setSecurityFindings(new ArrayList<>());
        project.setAiReviewJson(null);
        project.setDocumentationMarkdown(null);
        project.setStatus(ProjectStatus.GENERATING);
        projectRepository.save(project);

        List<GeneratedFile> allFiles;
        String testCommand = "mvn test";
        if (prompts.isFullStackRequirement(project.getRequirement())) {
            String domainRaw = callAndLogLlm(project, AgentRole.CODER, "GENERATE_DOMAIN",
                    prompts.generateDomainPrompt(project.getRequirement(), project.getAnalysisJson()));
            ResponseValidator.GeneratedBundle domainBundle = responseValidator.validateGeneratedFiles(domainRaw);
            allFiles = targetedDebugHelper.mergeFiles(
                    List.of(new GeneratedFile("backend/pom.xml", defaultSpringBootPomXml())),
                    domainBundle.files()
            );

            String apiRaw = callAndLogLlm(project, AgentRole.CODER, "GENERATE_API",
                    prompts.generateApiPrompt(project.getRequirement(), allFiles));
            ResponseValidator.GeneratedBundle apiBundle = responseValidator.validateGeneratedFiles(apiRaw);
            allFiles = targetedDebugHelper.mergeFiles(allFiles, apiBundle.files());

            String testsRaw = callAndLogLlm(project, AgentRole.TESTER, "GENERATE_TESTS",
                    prompts.generateBackendTestsPrompt(project.getRequirement(), allFiles));
            ResponseValidator.GeneratedBundle testsBundle = responseValidator.validateGeneratedFiles(testsRaw);
            allFiles = targetedDebugHelper.mergeFiles(allFiles, testsBundle.files());

            if (!hasFrontendEntrypoint(allFiles)) {
                String feRaw = callAndLogLlm(project, AgentRole.CODER, "GENERATE_FRONTEND",
                        prompts.generateFrontendPrompt(project.getRequirement(), allFiles));
                ResponseValidator.GeneratedBundle feBundle = responseValidator.validateGeneratedFiles(feRaw);
                allFiles = targetedDebugHelper.mergeFiles(allFiles, feBundle.files());
                allFiles = ensureFrontendBuildFiles(allFiles);
            }
        } else {
            String prompt = prompts.generatePrompt(project.getRequirement(), project.getAnalysisJson(), retrievedContext);
            String raw = callAndLogLlm(project, AgentRole.CODER, "GENERATE", prompt);
            ResponseValidator.GeneratedBundle bundle = responseValidator.validateGeneratedFiles(raw);
            allFiles = bundle.files();
            testCommand = bundle.testCommand();
        }

        project.setFiles(allFiles);
        project.setTestCommand(testCommand);
        project.setTestsPassed(false);
        project.setStatus(ProjectStatus.GENERATED);
        project.setUpdatedAt(Instant.now());

        contextStore.saveArtifacts(project.getId(), "GENERATE", testCommand, allFiles, null);
        return projectRepository.save(project);
    }

    private boolean hasPomXml(List<GeneratedFile> files) {
        if (files == null) return false;
        return files.stream().anyMatch(f -> "pom.xml".equals(f.getPath()));
    }

    private String defaultSpringBootPomXml() {
        return """
                <project xmlns="http://maven.apache.org/POM/4.0.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>org.springframework.boot</groupId>
                        <artifactId>spring-boot-starter-parent</artifactId>
                        <version>3.4.1</version>
                    </parent>
                    <groupId>com.velqon.generated</groupId>
                    <artifactId>fullstack-app</artifactId>
                    <version>0.1.0</version>
                    <properties>
                        <java.version>21</java.version>
                    </properties>
                    <dependencies>
                        <dependency>
                            <groupId>org.springframework.boot</groupId>
                            <artifactId>spring-boot-starter-web</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.springframework.boot</groupId>
                            <artifactId>spring-boot-starter-data-jpa</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.springframework.boot</groupId>
                            <artifactId>spring-boot-starter-validation</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>com.h2database</groupId>
                            <artifactId>h2</artifactId>
                        </dependency>
                        <dependency>
                            <groupId>org.springframework.boot</groupId>
                            <artifactId>spring-boot-starter-test</artifactId>
                            <scope>test</scope>
                        </dependency>
                    </dependencies>
                    <build>
                        <plugins>
                            <plugin>
                                <groupId>org.springframework.boot</groupId>
                                <artifactId>spring-boot-maven-plugin</artifactId>
                            </plugin>
                        </plugins>
                    </build>
                </project>
                """;
    }

    private List<GeneratedFile> ensureFrontendBuildFiles(List<GeneratedFile> files) {
        List<GeneratedFile> extras = new ArrayList<>();
        boolean hasPkg = files.stream().anyMatch(f -> "frontend/package.json".equals(f.getPath()));
        boolean hasVite = files.stream().anyMatch(f -> "frontend/vite.config.js".equals(f.getPath()));
        if (!hasPkg) {
            extras.add(new GeneratedFile("frontend/package.json", """
                    {
                      "name": "velqon-generated-frontend",
                      "private": true,
                      "version": "0.1.0",
                      "type": "module",
                      "scripts": {
                        "dev": "vite",
                        "build": "vite build"
                      },
                      "dependencies": {
                        "react": "^18.3.1",
                        "react-dom": "^18.3.1"
                      },
                      "devDependencies": {
                        "vite": "^5.4.11",
                        "@vitejs/plugin-react": "^4.3.4"
                      }
                    }
                    """));
        }
        if (!hasVite) {
            extras.add(new GeneratedFile("frontend/vite.config.js", """
                    import { defineConfig } from 'vite';
                    import react from '@vitejs/plugin-react';

                    export default defineConfig({
                      plugins: [react()],
                      base: './'
                    });
                    """));
        }
        return extras.isEmpty() ? files : targetedDebugHelper.mergeFiles(files, extras);
    }

    private boolean hasFrontendEntrypoint(List<GeneratedFile> files) {
        if (files == null) return false;
        return files.stream().anyMatch(f -> {
            if (f.getPath() == null) return false;
            String norm = f.getPath().replace('\\', '/');
            return norm.endsWith("frontend/package.json") || norm.endsWith("src/main/resources/static/index.html");
        });
    }

    public Project runTests(String projectId) {
        Project project = findProject(projectId);
        if (project.getFiles() == null || project.getFiles().isEmpty()) {
            throw new IllegalStateException("No generated files to test. Run generate first.");
        }
        SandboxRunner.RunResult result = sandboxRunner.runTests(
                project.getId(),
                project.getFiles(),
                project.getTestCommand()
        );
        contextStore.saveTestRun(project.getId(), project.getDebugAttempts(), project.getTestCommand(), result);

        project.setTestsPassed(result.passed());
        project.setTestExecutionStatus(result.passed() ? "PASSED" : "FAILED");
        project.setLastTestOutput(result.output());
        updateTestQualityGate(project, result);
        project.setStatus(result.passed() ? ProjectStatus.TESTS_PASSED : ProjectStatus.TESTS_FAILED);
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    public Project debug(String projectId) {
        return debug(projectId, (phase, msg) -> {});
    }

    public Project debug(String projectId, BiConsumer<String, String> progressCallback) {
        Project project = findProject(projectId);
        if (project.getFiles() == null || project.getFiles().isEmpty()) {
            throw new IllegalStateException("No generated files to debug. Run generate first.");
        }

        if (!project.isTestsPassed() && (project.getLastTestOutput() == null || project.getLastTestOutput().isBlank())) {
            project = runTests(projectId);
        }

        int maxRetries = properties.getPipeline().getMaxDebugRetries();
        int attempts = 0;

        while (!project.isTestsPassed() && attempts < maxRetries) {
            attempts++;
            long repairStart = System.currentTimeMillis();
            String trimmedError = targetedDebugHelper.trimMavenNoise(project.getLastTestOutput());

            progressCallback.accept("DEBUGGING", "Debugger analyzing failure (attempt " + attempts + "/" + maxRetries + ")");
            List<GeneratedFile> previousFiles = new ArrayList<>(project.getFiles());
            List<GeneratedFile> failingSubset = targetedDebugHelper.selectFailingFiles(
                    previousFiles,
                    project.getLastTestOutput()
            );
            ExecutionContext ctx = ensureExecutionContext(project);
            String retrievedContext = contextRetriever.buildContextBlock(
                    previousFiles, ctx.getRetrievedFiles(), properties.getPipeline().getMaxContextChars());
            String prompt = prompts.debugPrompt(
                    project.getRequirement(),
                    failingSubset,
                    trimmedError,
                    retrievedContext
            );
            String raw = callAndLogLlm(project, AgentRole.DEBUGGER, "DEBUG-" + attempts, prompt);
            ResponseValidator.GeneratedBundle bundle = responseValidator.validateGeneratedFiles(raw);
            if (!hasMaterialFileChanges(previousFiles, bundle.files())) {
                int totalAttempts = project.getDebugAttempts() + 1;
                ctx.getRepairHistory().add(new ExecutionContext.RepairAttemptRecord(
                        "SINGLE",
                        totalAttempts,
                        AgentRole.DEBUGGER.name(),
                        summarizeFirstErrorLine(trimmedError),
                        "Skipped redundant sandbox run: debugger produced no material file changes",
                        List.of(),
                        bundle.testCommand(),
                        false,
                        System.currentTimeMillis() - repairStart
                ));
                project.setDebugAttempts(totalAttempts);
                project.setStatus(ProjectStatus.TESTS_FAILED);
                project.setUpdatedAt(Instant.now());
                project = projectRepository.save(project);
                if (attempts == 1 || bundle.files().isEmpty()) {
                    progressCallback.accept("REPAIR_FAILED", "Debugger produced no material file changes; stopping repair loop");
                    break;
                }
                continue;
            }

            List<GeneratedFile> mergedFiles = targetedDebugHelper.mergeFiles(previousFiles, bundle.files());
            progressCallback.accept("RETESTING", "Retesting repaired code (attempt " + attempts + "/" + maxRetries + ")");
            SandboxRunner.RunResult result = sandboxRunner.runTests(
                    project.getId(),
                    mergedFiles,
                    bundle.testCommand()
            );

            int totalAttempts = project.getDebugAttempts() + 1;
            List<String> changedPaths = bundle.files().stream().map(GeneratedFile::getPath).toList();
            contextStore.saveArtifacts(project.getId(), "DEBUG-" + totalAttempts, bundle.testCommand(), mergedFiles, null);
            contextStore.saveTestRun(project.getId(), totalAttempts, bundle.testCommand(), result);

            ctx.getRepairHistory().add(new ExecutionContext.RepairAttemptRecord(
                    "SINGLE",
                    totalAttempts,
                    AgentRole.DEBUGGER.name(),
                    summarizeFirstErrorLine(trimmedError),
                    "Targeted repair applied to " + changedPaths.size() + " file(s)",
                    changedPaths,
                    bundle.testCommand(),
                    result.passed(),
                    System.currentTimeMillis() - repairStart
            ));

            project.setFiles(mergedFiles);
            project.setTestCommand(bundle.testCommand());
            project.setTestsPassed(result.passed());
            project.setTestExecutionStatus(result.passed() ? "PASSED" : "FAILED");
            project.setLastTestOutput(result.output());
            project.setDebugAttempts(totalAttempts);
            updateTestQualityGate(project, result);
            project.setStatus(result.passed() ? ProjectStatus.TESTS_PASSED : ProjectStatus.TESTS_FAILED);
            project.setUpdatedAt(Instant.now());
            project = projectRepository.save(project);

            if (result.passed()) {
                progressCallback.accept("REPAIR_RESOLVED", "Self-healing repair succeeded on attempt " + attempts);
            } else if (attempts >= maxRetries) {
                progressCallback.accept("REPAIR_FAILED", "Max repair attempts (" + maxRetries + ") reached; manual review required");
            }
        }
        return project;
    }

    private void updateTestQualityGate(Project project, SandboxRunner.RunResult result) {
        QualityGateReport gate = project.getQualityGate();
        String out = result.output() == null ? "" : result.output();
        boolean hasFrontend = hasFrontendEntrypoint(project.getFiles());
        if (result.passed()) {
            gate.setBackendBuild("PASSED");
            gate.setBackendTests("PASSED");
            gate.setFrontendBuild(hasFrontend ? "PASSED" : "NOT_CONFIGURED");
        } else {
            boolean frontendFailed = out.contains("React frontend build failed");
            boolean compileFailed = out.contains("COMPILATION ERROR") || out.contains("Failed to execute goal org.apache.maven.plugins:maven-compiler-plugin");
            gate.setFrontendBuild(hasFrontend ? (frontendFailed ? "FAILED" : "PASSED") : "NOT_CONFIGURED");
            gate.setBackendBuild(compileFailed ? "FAILED" : (frontendFailed ? "NOT_RUN" : "PASSED"));
            gate.setBackendTests((frontendFailed || compileFailed) ? "BLOCKED" : "FAILED");
        }
        gate.setUpdatedAt(Instant.now());
    }

    private String normalizeErrorSignature(String trimmedOutput) {
        if (trimmedOutput == null) return "";
        return trimmedOutput.replaceAll("\\s+", " ").trim();
    }

    private boolean hasMaterialFileChanges(List<GeneratedFile> existing, List<GeneratedFile> proposed) {
        if (proposed == null || proposed.isEmpty()) {
            return false;
        }
        Map<String, String> existingByPath = new LinkedHashMap<>();
        if (existing != null) {
            for (GeneratedFile f : existing) {
                existingByPath.put(f.getPath(), f.getContent() == null ? "" : f.getContent());
            }
        }
        for (GeneratedFile f : proposed) {
            String prev = existingByPath.get(f.getPath());
            String next = f.getContent() == null ? "" : f.getContent();
            if (prev == null || !prev.equals(next)) {
                return true;
            }
        }
        return false;
    }

    public Project generateDocs(String projectId) {
        Project project = findProject(projectId);
        if (project.getFiles() == null || project.getFiles().isEmpty()) {
            throw new IllegalStateException("Run generate before docs.");
        }
        String prompt = prompts.docsPrompt(
                project.getRequirement(),
                project.getAnalysisJson() == null ? "{}" : project.getAnalysisJson(),
                project.getFiles()
        );
        String raw = callAndLogLlm(project, AgentRole.ARCHITECT, "DOCS", prompt);
        String markdown = responseValidator.validateDocs(raw);

        project.setDocumentationMarkdown(markdown);
        project.setStatus(project.isTestsPassed() ? ProjectStatus.DOCS_GENERATED : ProjectStatus.TESTS_FAILED);
        project.setUpdatedAt(Instant.now());

        contextStore.saveArtifacts(project.getId(), "DOCS", project.getTestCommand(), project.getFiles(), markdown);
        return projectRepository.save(project);
    }

    public Project review(String projectId) {
        Project project = findProject(projectId);
        if (project.getFiles() == null || project.getFiles().isEmpty()) {
            throw new IllegalStateException("Run generate before review.");
        }
        String prompt = prompts.reviewPrompt(
                project.getRequirement(),
                project.getFiles(),
                project.getLastTestOutput()
        );
        String raw = callAndLogLlm(project, AgentRole.REVIEWER, "REVIEW", prompt);
        project.setAiReviewJson(responseValidator.stripCodeFences(raw));
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    public Project securityScan(String projectId) {
        Project project = findProject(projectId);
        SecurityScanner.ScanResult scan = securityScanner.scan(project.getFiles());
        project.setSecurityScanPassed(scan.passed());
        project.setSecurityScanStatus(scan.status());
        project.setSecurityFindings(scan.findings());
        project.getQualityGate().setSecurityScan(scan.passed() ? "PASSED" : "FAILED");
        project.getQualityGate().setUpdatedAt(Instant.now());
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    public Project markProjectStatus(String projectId, ProjectStatus status) {
        Project project = findProject(projectId);
        project.setStatus(status);
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    public Project deploy(String projectId, boolean approved) {
        Project project = findProject(projectId);
        if (project.getStatus() == ProjectStatus.DEPLOYED) {
            return project;
        }
        if (!approved && !project.isReviewApproved()) {
            throw new IllegalStateException("Developer review approval is required before deployment.");
        }
        if (!project.isTestsPassed()) {
            throw new IllegalStateException("Cannot deploy before tests pass.");
        }
        if (!project.getSolutions().isEmpty()
                && (project.getAiReviewJson() == null || project.getAiReviewJson().isBlank())) {
            throw new IllegalStateException("Selected solution must complete AI review before deployment.");
        }
        if (project.getAiReviewJson() != null && !project.getAiReviewJson().isBlank()
                && !isAiReviewApproved(project.getAiReviewJson())) {
            throw new IllegalStateException("AI review rejected this solution; resolve review issues before deployment.");
        }
        SecurityScanner.ScanResult scan = securityScanner.scan(project.getFiles());
        project.setSecurityScanPassed(scan.passed());
        project.setSecurityFindings(scan.findings());
        if (!scan.passed()) {
            projectRepository.save(project);
            throw new IllegalStateException("Security scan failed: " + String.join("; ", scan.findings()));
        }

        String summary = "Deployment approved and package prepared for Docker/Git target ("
                + project.getFiles().size() + " files).";
        project.setReviewApproved(true);
        project.setStatus(ProjectStatus.DEPLOYED);
        project.setDeploymentSummary(summary);
        project.setUpdatedAt(Instant.now());
        ensureExecutionContext(project).setDeliverable(deliverableBuilder.build(project));

        contextStore.saveDeployment(project.getId(), true, summary);
        return projectRepository.save(project);
    }

    public SandboxRunner.PreviewResult startPreview(String projectId, String command) {
        Project project = findProject(projectId);
        List<GeneratedFile> files = project.getFiles();
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("Project has no generated files to preview.");
        }
        SandboxRunner.PreviewResult res = sandboxRunner.startPreview(project.getId(), files, command);
        project.getQualityGate().setIntegrationPreview((res != null && res.running() && res.healthy()) ? "PASSED" : "FAILED");
        project.getQualityGate().setUpdatedAt(Instant.now());
        project.setUpdatedAt(Instant.now());
        projectRepository.save(project);
        return res;
    }

    public void stopPreview(String projectId) {
        Project project = findProject(projectId);
        sandboxRunner.stopPreview(project.getId());
    }

    public void deleteProject(String projectId) {
        Project project = findProject(projectId);
        try {
            sandboxRunner.deleteWorkspace(project.getId());
        } catch (Exception ignored) {
            // Ensure MongoDB deletion still completes if sandbox is unreachable
        }
        sandboxRunner.cleanupProjectDir(project.getId());
        projectRepository.delete(project);
    }

    public SandboxRunner.PreviewResult getPreviewStatus(String projectId) {
        Project project = findProject(projectId);
        return sandboxRunner.getPreviewStatus(project.getId());
    }

    public SandboxRunner.ProxyResponse proxyPreview(
            String projectId, String method, String subPath, String query, byte[] body, String contentType
    ) {
        return sandboxRunner.proxyPreview(projectId, method, subPath, query, body, contentType);
    }

    public byte[] downloadZip(String projectId) {
        Project project = findProject(projectId);
        return buildZipBytes(project.getFiles(), project.getDocumentationMarkdown());
    }

    public byte[] downloadSolutionZip(String projectId, String solutionId) {
        Project project = findProject(projectId);
        SolutionCandidate sol = findSolution(project, solutionId);
        return buildZipBytes(sol.getFiles(), sol.getDocumentationMarkdown());
    }

    public synchronized Project initSolutions(String projectId) {
        Project project = findProject(projectId);
        if (project.getSolutions() == null || project.getSolutions().isEmpty()) {
            List<SolutionCandidate> candidates = new ArrayList<>();
            candidates.add(createCandidate("sol-a", "BALANCED", "Solution A – Balanced"));
            candidates.add(createCandidate("sol-b", "PERFORMANCE", "Solution B – Performance"));
            candidates.add(createCandidate("sol-c", "MAINTAINABILITY", "Solution C – Maintainability & Scalability"));
            project.setSolutions(candidates);
            project.setUpdatedAt(Instant.now());
            project = projectRepository.save(project);
        }
        return project;
    }

    public Project selectSolution(String projectId, String solutionId) {
        Project project = findProject(projectId);
        SolutionCandidate sol = findSolution(project, solutionId);
        project.setSelectedSolutionId(sol.getSolutionId());
        project.setFiles(new ArrayList<>(sol.getFiles()));
        project.setTestCommand(sol.getTestCommand());
        project.setTestsPassed(sol.isTestsPassed());
        project.setLastTestOutput(sol.getLastTestOutput());
        project.setDebugAttempts(sol.getDebugAttempts());
        project.setDocumentationMarkdown(sol.getDocumentationMarkdown());
        project.setAiReviewJson(sol.getAiReviewJson());
        project.setSecurityScanPassed(sol.isSecurityScanPassed());
        project.setSecurityFindings(new ArrayList<>(sol.getSecurityFindings()));
        project.setReviewApproved(false);
        project.setUpdatedAt(Instant.now());
        ensureExecutionContext(project).setDeliverable(deliverableBuilder.build(project));
        return projectRepository.save(project);
    }

    public Project chat(String projectId, String message, List<GeneratedFile> attachedFiles) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Message must not be blank.");
        }
        Project project = findProject(projectId);
        ExecutionContext ctx = ensureExecutionContext(project);
        List<GeneratedFile> contextFiles = new ArrayList<>(project.getFiles() == null ? List.of() : project.getFiles());
        if (attachedFiles != null && !attachedFiles.isEmpty()) {
            for (GeneratedFile f : attachedFiles) {
                responseValidator.validateSafeRelativePath(f.getPath());
            }
            contextFiles = targetedDebugHelper.mergeFiles(contextFiles, attachedFiles);
            project.setFiles(contextFiles);
        }
        contextRetriever.populateContext(ctx, message.trim(), contextFiles);

        StringBuilder prompt = new StringBuilder();
        prompt.append("You are VELQON, an autonomous senior software engineering assistant.\n");
        prompt.append("Project requirement: ").append(project.getRequirement()).append("\n");
        if (!ctx.getDependencies().isEmpty()) {
            prompt.append("Dependencies: ").append(String.join(", ", ctx.getDependencies())).append("\n");
        }
        if (!contextFiles.isEmpty()) {
            prompt.append("Project files (inspected ").append(ctx.getRetrievedFiles().size()).append("):\n");
            for (ExecutionContext.RetrievedFileRef ref : ctx.getRetrievedFiles()) {
                contextFiles.stream().filter(f -> ref.path().equals(f.getPath())).findFirst().ifPresent(f ->
                        prompt.append("### ").append(f.getPath()).append("\n").append(f.getContent()).append("\n\n"));
            }
        }
        List<Project.WorkspaceMessage> history = project.getConversation();
        if (history != null && !history.isEmpty()) {
            int start = Math.max(0, history.size() - 6);
            prompt.append("Recent conversation:\n");
            for (int i = start; i < history.size(); i++) {
                Project.WorkspaceMessage m = history.get(i);
                prompt.append(m.role()).append(": ").append(m.content()).append("\n");
            }
        }
        prompt.append("User instruction: ").append(message.trim()).append("\n");
        prompt.append("Respond with clear engineering analysis and concrete next steps (no JSON wrapper required).");

        ModelSelector.SelectionDecision decision = modelSelector.selectFor(AgentRole.ARCHITECT, "CHAT", prompt.length());
        LlmClient.LlmResponse response = callAndLogLlmDetailed(project, AgentRole.ARCHITECT, "CHAT", prompt.toString());

        List<String> attachedNames = attachedFiles == null ? List.of()
                : attachedFiles.stream().map(GeneratedFile::getPath).toList();
        project.getConversation().add(new Project.WorkspaceMessage(
                "user", message.trim(), null, null, Instant.now(), attachedNames));
        project.getConversation().add(new Project.WorkspaceMessage(
                "assistant", response.text(), decision.provider(), decision.model(), Instant.now(), List.of()));
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    public Project executeSolution(
            String projectId,
            String solutionId,
            BiConsumer<String, String> progressCallback
    ) {
        Project project = findProject(projectId);
        SolutionCandidate sol = findSolution(project, solutionId);
        long totalStart = System.currentTimeMillis();
        int[] tokenTotals = new int[]{0, 0};

        try {
            if ("FAILED".equals(sol.getStatus()) || "BLOCKED_BUDGET".equals(sol.getStatus())) {
                sol.setRetryCount(sol.getRetryCount() + 1);
            }
            sol.setBuildId(project.getCurrentBuildId());
            sol.setErrorMessage(null);
            sol.setStatus("GENERATING");
            progressCallback.accept("GENERATING", sol.getLabel() + ": generating code");
            saveProject(project);

            String genPrompt = prompts.generateWithStrategyPrompt(
                    project.getRequirement(),
                    project.getAnalysisJson(),
                    sol.getLabel(),
                    strategyGuidance(sol.getStrategy())
            );
            LlmClient.LlmResponse genResp = callAndLogLlmDetailed(project, AgentRole.CODER, "GENERATE:" + solutionId, genPrompt);
            tokenTotals[0] += genResp.inputTokens();
            tokenTotals[1] += genResp.outputTokens();
            ResponseValidator.GeneratedBundle bundle = responseValidator.validateGeneratedFiles(genResp.text());
            sol.setFiles(bundle.files());
            sol.setTestCommand(bundle.testCommand());
            contextRetriever.populateContext(ensureExecutionContext(project), project.getRequirement(), bundle.files());
            contextStore.saveArtifacts(project.getId(), "GENERATE:" + solutionId, bundle.testCommand(), bundle.files(), null);

            String sandboxId = project.getId() + "-" + sol.getSolutionId();
            sol.setStatus("TESTING");
            progressCallback.accept("TESTING", sol.getLabel() + ": running tests");
            saveProject(project);
            SandboxRunner.RunResult testRes = sandboxRunner.runTests(sandboxId, sol.getFiles(), sol.getTestCommand());
            contextStore.saveTestRun(project.getId(), 0, sol.getTestCommand(), testRes);
            sol.setTestsPassed(testRes.passed());
            sol.setTestExecutionStatus(testRes.passed() ? "PASSED" : "FAILED");
            sol.setLastTestOutput(testRes.output());
            String lastJacocoCsv = testRes.jacocoCsv();

            int attempts = 0;
            int maxRetries = properties.getPipeline().getMaxDebugRetries();
            while (!sol.isTestsPassed() && attempts < maxRetries) {
                attempts++;
                sol.setStatus("DEBUGGING");
                progressCallback.accept("DEBUGGING", sol.getLabel() + ": debug retry " + attempts + "/" + maxRetries);
                saveProject(project);

                long repairStart = System.currentTimeMillis();
                String originalError = targetedDebugHelper.trimMavenNoise(sol.getLastTestOutput());
                List<GeneratedFile> failingSubset = targetedDebugHelper.selectFailingFiles(sol.getFiles(), sol.getLastTestOutput());
                String trimmedOutput = originalError;
                String debugPrompt = prompts.debugPrompt(project.getRequirement(), failingSubset, trimmedOutput);
                AgentRole role = (attempts % 2 == 1) ? AgentRole.CODER : AgentRole.TESTER;
                LlmClient.LlmResponse dbgResp = callAndLogLlmDetailed(project, role, "DEBUG:" + solutionId + "-" + attempts, debugPrompt);
                tokenTotals[0] += dbgResp.inputTokens();
                tokenTotals[1] += dbgResp.outputTokens();

                ResponseValidator.GeneratedBundle fixed = responseValidator.validateGeneratedFiles(dbgResp.text());
                List<GeneratedFile> merged = targetedDebugHelper.mergeFiles(sol.getFiles(), fixed.files());
                SandboxRunner.RunResult retryRes = sandboxRunner.runTests(sandboxId, merged, fixed.testCommand());
                contextStore.saveTestRun(project.getId(), attempts, fixed.testCommand(), retryRes);

                ensureExecutionContext(project).getRepairHistory().add(new ExecutionContext.RepairAttemptRecord(
                        solutionId,
                        attempts,
                        role.name(),
                        summarizeFirstErrorLine(originalError),
                        "Automated repair targeting " + failingSubset.size() + " file(s)",
                        fixed.files().stream().map(GeneratedFile::getPath).toList(),
                        fixed.testCommand(),
                        retryRes.passed(),
                        System.currentTimeMillis() - repairStart
                ));

                sol.setFiles(merged);
                sol.setTestCommand(fixed.testCommand());
                sol.setTestsPassed(retryRes.passed());
                sol.setTestExecutionStatus(retryRes.passed() ? "PASSED" : "FAILED");
                sol.setLastTestOutput(retryRes.output());
                sol.setDebugAttempts(attempts);
                lastJacocoCsv = retryRes.jacocoCsv();
            }

            Double cov = parseJacocoCsvOrNull(lastJacocoCsv);
            if (cov == null) {
                cov = readJacocoCoverageOrNull(sandboxRunner.resolveProjectDir(sandboxId));
            }
            if (cov == null && sol.isTestsPassed() && sol.getTestCommand() != null && sol.getTestCommand().startsWith("mvn")) {
                SandboxRunner.RunResult jacocoRes = sandboxRunner.runTests(
                        sandboxId,
                        sol.getFiles(),
                        "mvn -q org.jacoco:jacoco-maven-plugin:0.8.12:prepare-agent test org.jacoco:jacoco-maven-plugin:0.8.12:report"
                );
                cov = parseJacocoCsvOrNull(jacocoRes.jacocoCsv());
                if (cov == null) {
                    cov = readJacocoCoverageOrNull(sandboxRunner.resolveProjectDir(sandboxId));
                }
            }
            sol.setCoveragePercent(cov);
            sandboxRunner.cleanupProjectDir(sandboxId);

            sol.setStatus("DOCUMENTING");
            progressCallback.accept("DOCUMENTING", sol.getLabel() + ": generating docs");
            saveProject(project);
            String docsPrompt = prompts.docsPrompt(project.getRequirement(), project.getAnalysisJson(), sol.getFiles());
            LlmClient.LlmResponse docsResp = callAndLogLlmDetailed(project, AgentRole.ARCHITECT, "DOCS:" + solutionId, docsPrompt);
            tokenTotals[0] += docsResp.inputTokens();
            tokenTotals[1] += docsResp.outputTokens();
            sol.setDocumentationMarkdown(responseValidator.validateDocs(docsResp.text()));

            sol.setStatus("REVIEWING");
            progressCallback.accept("REVIEWING", sol.getLabel() + ": running AI review");
            saveProject(project);
            String revPrompt = prompts.reviewPrompt(project.getRequirement(), sol.getFiles(), sol.getLastTestOutput());
            LlmClient.LlmResponse revResp = callAndLogLlmDetailed(project, AgentRole.REVIEWER, "REVIEW:" + solutionId, revPrompt);
            tokenTotals[0] += revResp.inputTokens();
            tokenTotals[1] += revResp.outputTokens();
            String cleanedReview = responseValidator.stripCodeFences(revResp.text());
            sol.setAiReviewJson(cleanedReview);
            populateReviewScores(sol, cleanedReview);

            sol.setStatus("SECURITY_SCANNING");
            progressCallback.accept("SECURITY_SCANNING", sol.getLabel() + ": running security scan");
            saveProject(project);
            SecurityScanner.ScanResult scan = securityScanner.scan(sol.getFiles());
            sol.setSecurityScanPassed(scan.passed());
            sol.setSecurityScanStatus(scan.status());
            sol.setSecurityFindings(scan.findings());

            sol.setInputTokens(tokenTotals[0]);
            sol.setOutputTokens(tokenTotals[1]);
            sol.setLatencyMs(System.currentTimeMillis() - totalStart);
            sol.setStatus("COMPLETED");
        } catch (TokenBudgetExceededException budgetEx) {
            sol.setInputTokens(tokenTotals[0]);
            sol.setOutputTokens(tokenTotals[1]);
            sol.setLatencyMs(System.currentTimeMillis() - totalStart);
            sol.setStatus("BLOCKED_BUDGET");
            sol.setTestExecutionStatus("BLOCKED");
            sol.setSecurityScanStatus("BLOCKED");
            sol.setErrorMessage(budgetEx.getMessage());
            project.setUpdatedAt(Instant.now());
            projectRepository.save(project);
            throw budgetEx;
        } catch (Exception e) {
            sol.setInputTokens(tokenTotals[0]);
            sol.setOutputTokens(tokenTotals[1]);
            sol.setLatencyMs(System.currentTimeMillis() - totalStart);
            sol.setStatus("FAILED");
            sol.setErrorMessage(e.getMessage());
        }

        project.setRecommendedSolutionId(computeRecommendedSolutionId(project.getSolutions()));
        if (project.getSelectedSolutionId() == null && project.getRecommendedSolutionId() != null) {
            project.setSelectedSolutionId(project.getRecommendedSolutionId());
        }
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    private SolutionCandidate createCandidate(String id, String strategy, String label) {
        SolutionCandidate sol = new SolutionCandidate();
        sol.setSolutionId(id);
        sol.setStrategy(strategy);
        sol.setLabel(label);
        sol.setStatus("QUEUED");
        return sol;
    }

    private String strategyGuidance(String strategy) {
        return switch (strategy) {
            case "PERFORMANCE" -> "Optimize for low latency, minimal allocations, and efficient data structures.";
            case "MAINTAINABILITY" -> "Optimize for clean interfaces, modular separation of concerns, and extensibility.";
            default -> "Balance clarity, performance, and simplicity with idiomatic Java 21.";
        };
    }

    private SolutionCandidate findSolution(Project project, String solutionId) {
        return project.getSolutions().stream()
                .filter(s -> s.getSolutionId().equals(solutionId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Solution not found: " + solutionId));
    }

    private String computeRecommendedSolutionId(List<SolutionCandidate> solutions) {
        return solutions.stream()
                .filter(s -> "COMPLETED".equals(s.getStatus()) && s.isTestsPassed() && s.isSecurityScanPassed())
                .min(Comparator.comparingInt(SolutionCandidate::getDebugAttempts)
                        .thenComparingLong(SolutionCandidate::getLatencyMs))
                .map(SolutionCandidate::getSolutionId)
                .orElse(null);
    }

    private void populateReviewScores(SolutionCandidate sol, String reviewJson) {
        try {
            JsonNode node = new ObjectMapper().readTree(reviewJson);
            if (node.has("codeQualityScore") && node.get("codeQualityScore").isInt()) {
                sol.setCodeQualityScore(node.get("codeQualityScore").asInt());
            }
            if (node.has("architectureScore") && node.get("architectureScore").isInt()) {
                sol.setArchitectureScore(node.get("architectureScore").asInt());
            }
            if (node.has("maintainabilityScore") && node.get("maintainabilityScore").isInt()) {
                sol.setMaintainabilityScore(node.get("maintainabilityScore").asInt());
            }
        } catch (Exception ignored) {
            // Leave scores null if reviewer output didn't include numeric fields
        }
    }

    private Double parseJacocoCsvOrNull(String csvContent) {
        if (csvContent == null || csvContent.isBlank()) {
            return null;
        }
        try {
            String[] lines = csvContent.split("\\R");
            long missed = 0, covered = 0;
            for (int i = 1; i < lines.length; i++) {
                String[] cols = lines[i].split(",");
                if (cols.length >= 9) {
                    missed += Long.parseLong(cols[7].trim());
                    covered += Long.parseLong(cols[8].trim());
                }
            }
            long total = missed + covered;
            return total == 0 ? null : (covered * 100.0) / total;
        } catch (Exception e) {
            return null;
        }
    }

    private Double readJacocoCoverageOrNull(Path projectDir) {
        Path csv = projectDir.resolve("target/site/jacoco/jacoco.csv");
        if (!Files.exists(csv)) {
            return null;
        }
        try {
            return parseJacocoCsvOrNull(Files.readString(csv));
        } catch (Exception e) {
            return null;
        }
    }

    private Project saveProject(Project project) {
        project.setUpdatedAt(Instant.now());
        return projectRepository.save(project);
    }

    private byte[] buildZipBytes(List<GeneratedFile> files, String docsMarkdown) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos)) {

            for (GeneratedFile file : files) {
                responseValidator.validateSafeRelativePath(file.getPath());
                zos.putNextEntry(new ZipEntry(file.getPath()));
                zos.write(file.getContent().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }

            if (docsMarkdown != null && !docsMarkdown.isBlank()) {
                zos.putNextEntry(new ZipEntry("README_GENERATED.md"));
                zos.write(docsMarkdown.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }

            zos.finish();
            return baos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create zip archive: " + e.getMessage(), e);
        }
    }

    public void assertTokenBudgetAvailable(String projectId, int solutionCount) {
        Project project = findProject(projectId);
        long perSolution = Math.max(1000L, properties.getPipeline().getEstimatedSolutionTokens());
        long estimated = perSolution * Math.max(1, solutionCount);
        contextStore.checkTokenBudgetAvailable(project.getUserId(), estimated);
    }

    public String startBuild(String projectId, String mode) {
        Project project = findProject(projectId);
        String buildId = "bld-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        project.setCurrentBuildId(buildId);
        List<Project.BuildRecord> builds = new ArrayList<>(project.getBuilds() == null ? List.of() : project.getBuilds());
        builds.add(0, new Project.BuildRecord(buildId, mode, "RUNNING", new ArrayList<>(), 0, Instant.now(), null));
        if (builds.size() > 20) {
            builds = new ArrayList<>(builds.subList(0, 20));
        }
        project.setBuilds(builds);
        project.setUpdatedAt(Instant.now());
        projectRepository.save(project);
        return buildId;
    }

    public void completeBuild(String projectId, String buildId, String status) {
        if (buildId == null) return;
        Project project = findProject(projectId);
        List<Project.BuildRecord> builds = new ArrayList<>(project.getBuilds() == null ? List.of() : project.getBuilds());
        List<String> solIds = project.getSolutions() == null ? List.of()
                : project.getSolutions().stream()
                .filter(s -> buildId.equals(s.getBuildId()))
                .map(SolutionCandidate::getSolutionId)
                .toList();
        int fileCount = project.getFiles() == null ? 0 : project.getFiles().size();
        for (int i = 0; i < builds.size(); i++) {
            Project.BuildRecord b = builds.get(i);
            if (buildId.equals(b.buildId())) {
                builds.set(i, new Project.BuildRecord(
                        b.buildId(), b.mode(), status, solIds, fileCount, b.startedAt(), Instant.now()));
                break;
            }
        }
        project.setBuilds(builds);
        project.setUpdatedAt(Instant.now());
        projectRepository.save(project);
    }

    public int getSolutionRetryCount(String projectId, String solutionId) {
        Project project = findProject(projectId);
        return findSolution(project, solutionId).getRetryCount();
    }

    public ContextStoreService.TokenReservation reserveTokenBudgetForPipeline(String projectId, int solutionCount) {
        Project project = findProject(projectId);
        long perSolution = Math.max(1000L, properties.getPipeline().getEstimatedSolutionTokens());
        long estimated = perSolution * Math.max(1, solutionCount);
        return contextStore.reserveTokens(project.getUserId(), estimated, "pipeline:" + projectId);
    }

    public void reconcileTokenBudgetReservation(ContextStoreService.TokenReservation reservation, long actualTokens) {
        contextStore.reconcileReservation(reservation, actualTokens);
    }

    public void releaseTokenBudgetReservation(ContextStoreService.TokenReservation reservation) {
        contextStore.releaseReservation(reservation);
    }

    private String callAndLogLlm(Project project, AgentRole role, String phase, String prompt) {
        return callAndLogLlmDetailed(project, role, phase, prompt).text();
    }

    private LlmClient.LlmResponse callAndLogLlmDetailed(Project project, AgentRole role, String phase, String prompt) {
        contextStore.checkTokenLimit(project.getUserId());
        ModelSelector.SelectionDecision decision = modelSelector.selectFor(
                role,
                phase,
                prompt == null ? 0 : prompt.length(),
                project.getPreferredProvider(),
                project.getPreferredModel()
        );
        LlmClient.LlmResponse response = agentRouter.runAs(role, prompt, decision);
        modelSelector.recordDecision(ensureExecutionContext(project), phase, role, decision, response);
        contextStore.savePromptLog(project.getId(), role.name() + ":" + phase, prompt, response);
        contextStore.recordTokenUsage(project.getUserId(), response.inputTokens(), response.outputTokens());
        return response;
    }

    private ExecutionContext ensureExecutionContext(Project project) {
        if (project.getExecutionContext() == null) {
            ExecutionContext ctx = new ExecutionContext();
            ctx.setOriginalPrompt(project.getRequirement());
            contextRetriever.populateContext(ctx, project.getRequirement(), project.getFiles());
            project.setExecutionContext(ctx);
        }
        return project.getExecutionContext();
    }

    private void populateTasksFromPlan(ExecutionContext ctx, JsonNode planNode) {
        if (planNode == null || !planNode.isArray()) {
            return;
        }
        List<ExecutionContext.TaskPlanItem> tasks = new ArrayList<>();
        int idx = 1;
        for (JsonNode step : planNode) {
            tasks.add(new ExecutionContext.TaskPlanItem("T" + idx++, step.asText(), "CODER", "PLANNED"));
        }
        ctx.setTasks(tasks);
    }

    private String summarizeFirstErrorLine(String output) {
        if (output == null || output.isBlank()) {
            return "Build/test failure";
        }
        for (String line : output.split("\\R")) {
            if (line.contains("[ERROR]") || line.contains("AssertionFailedError") || line.contains("Exception")) {
                return line.length() > 200 ? line.substring(0, 200) : line;
            }
        }
        String trimmed = output.trim();
        return trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed;
    }

    private boolean isAiReviewApproved(String aiReviewJson) {
        try {
            JsonNode node = new ObjectMapper().readTree(aiReviewJson);
            return !node.has("approved") || node.get("approved").asBoolean(true);
        } catch (Exception e) {
            return true;
        }
    }

    private Project findProject(String projectId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new IllegalArgumentException("Project not found: " + projectId));
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()) {
            if (project.getUserId() == null) {
                throw new IllegalArgumentException("Access denied to project: " + projectId);
            }
            UserDocument user = contextStore.findUserByUsername(auth.getName())
                    .orElseThrow(() -> new IllegalArgumentException("Access denied to project: " + projectId));
            if (!project.getUserId().equals(user.getId())) {
                throw new IllegalArgumentException("Access denied to project: " + projectId);
            }
        } else if (project.getUserId() != null) {
            throw new IllegalArgumentException("Authentication required to access project: " + projectId);
        }
        return project;
    }
}
