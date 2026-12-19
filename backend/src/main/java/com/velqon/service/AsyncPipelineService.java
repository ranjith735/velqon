package com.velqon.service;

import com.velqon.model.PipelineJobDocument;
import com.velqon.model.Project;
import com.velqon.model.SolutionCandidate;
import com.velqon.repository.PipelineJobRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

@Service
public class AsyncPipelineService {

    private static final Set<String> TERMINAL_STATES = Set.of(
            "MULTI_PIPELINE_COMPLETED",
            "READY_FOR_REVIEW",
            "COMPLETED_WITH_TEST_FAILURES",
            "FAILED",
            "INTERRUPTED"
    );

    private static final Set<String> ACTIVE_STATES = Set.of(
            "QUEUED",
            "ANALYZING",
            "GENERATING",
            "TESTING",
            "DEBUGGING",
            "DOCUMENTING",
            "REVIEWING",
            "SECURITY_SCANNING",
            "SOLUTION_STARTED",
            "SOLUTION_COMPLETED",
            "SOLUTION_FAILED"
    );

    private final PipelineService pipelineService;
    private final PipelineJobRepository jobRepository;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final Set<String> activeProjects = ConcurrentHashMap.newKeySet();

    public AsyncPipelineService(PipelineService pipelineService, PipelineJobRepository jobRepository) {
        this.pipelineService = pipelineService;
        this.jobRepository = jobRepository;
    }

    @PostConstruct
    public void recoverInterruptedJobs() {
        List<PipelineJobDocument> staleJobs = jobRepository.findByStateIn(ACTIVE_STATES);
        for (PipelineJobDocument doc : staleJobs) {
            doc.setState("INTERRUPTED");
            doc.setMessage("Job interrupted by backend restart");
            doc.setUpdatedAt(Instant.now());
            jobRepository.save(doc);
        }
    }

    public SseEmitter subscribe(String projectId) {
        pipelineService.getStatus(projectId);
        SseEmitter emitter = new SseEmitter(0L);
        emitters.computeIfAbsent(projectId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> removeEmitter(projectId, emitter));
        emitter.onTimeout(() -> removeEmitter(projectId, emitter));
        emitter.onError(ex -> removeEmitter(projectId, emitter));

        sendEvent(projectId, "connected", "Subscribed to pipeline events");
        return emitter;
    }

    public void assertNoActiveJob(String projectId) {
        if (jobRepository.existsByProjectIdAndStateIn(projectId, ACTIVE_STATES) || activeProjects.contains(projectId)) {
            throw new IllegalStateException("Pipeline is already running for project: " + projectId);
        }
    }

    public JobStatus enqueueFullPipeline(String projectId) {
        String owner = requireAuthenticatedUsername();
        pipelineService.getStatus(projectId);
        if (jobRepository.existsByProjectIdAndStateIn(projectId, ACTIVE_STATES) || !activeProjects.add(projectId)) {
            throw new IllegalStateException("Pipeline is already running for project: " + projectId);
        }

        try {
            String jobId = UUID.randomUUID().toString();
            PipelineJobDocument doc = persistNewJob(jobId, projectId, owner, "QUEUED", "Pipeline queued");
            sendEvent(projectId, "QUEUED", "Pipeline job " + jobId + " queued");

            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            executor.submit(() -> runPipelineTask(jobId, projectId, auth));
            return toJobStatus(doc);
        } catch (RuntimeException e) {
            activeProjects.remove(projectId);
            throw e;
        }
    }

    public JobStatus enqueueMultiSolution(String projectId) {
        String owner = requireAuthenticatedUsername();
        pipelineService.getStatus(projectId);
        if (jobRepository.existsByProjectIdAndStateIn(projectId, ACTIVE_STATES) || !activeProjects.add(projectId)) {
            throw new IllegalStateException("Pipeline is already running for project: " + projectId);
        }

        try {
            String jobId = UUID.randomUUID().toString();
            PipelineJobDocument doc = persistNewJob(jobId, projectId, owner, "QUEUED", "Multi-solution pipeline queued");
            sendEvent(projectId, "QUEUED", "Multi-solution job " + jobId + " queued");

            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            executor.submit(() -> runMultiSolutionTask(jobId, projectId, auth, null));
            return toJobStatus(doc);
        } catch (RuntimeException e) {
            activeProjects.remove(projectId);
            throw e;
        }
    }

    public JobStatus enqueueRetrySolution(String projectId, String solutionId) {
        String owner = requireAuthenticatedUsername();
        pipelineService.getStatus(projectId);
        if (jobRepository.existsByProjectIdAndStateIn(projectId, ACTIVE_STATES) || !activeProjects.add(projectId)) {
            throw new IllegalStateException("Pipeline is already running for project: " + projectId);
        }

        try {
            String jobId = UUID.randomUUID().toString();
            PipelineJobDocument doc = persistNewJob(jobId, projectId, owner, "QUEUED", "Retrying " + solutionId);
            sendEvent(projectId, "QUEUED", "Retrying solution " + solutionId);

            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            executor.submit(() -> runMultiSolutionTask(jobId, projectId, auth, solutionId));
            return toJobStatus(doc);
        } catch (RuntimeException e) {
            activeProjects.remove(projectId);
            throw e;
        }
    }

    public JobStatus getJobStatus(String jobId) {
        if (jobId == null || jobId.isBlank()) {
            throw new IllegalArgumentException("Job not found");
        }
        String caller = requireAuthenticatedUsername();
        PipelineJobDocument doc = jobRepository.findByJobIdAndOwnerUsername(jobId, caller)
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));
        if (doc.getOwnerUsername() == null || !doc.getOwnerUsername().equals(caller)) {
            throw new IllegalArgumentException("Job not found: " + jobId);
        }
        return toJobStatus(doc);
    }

    private String requireAuthenticatedUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null || auth.getName().isBlank()) {
            throw new IllegalArgumentException("Authentication required.");
        }
        return auth.getName();
    }

    private PipelineJobDocument persistNewJob(
            String jobId,
            String projectId,
            String ownerUsername,
            String state,
            String message
    ) {
        Instant now = Instant.now();
        PipelineJobDocument doc = new PipelineJobDocument();
        doc.setJobId(jobId);
        doc.setProjectId(projectId);
        doc.setOwnerUsername(ownerUsername);
        doc.setState(state);
        doc.setMessage(message);
        doc.setCreatedAt(now);
        doc.setUpdatedAt(now);
        return jobRepository.save(doc);
    }

    private JobStatus toJobStatus(PipelineJobDocument doc) {
        return new JobStatus(doc.getJobId(), doc.getProjectId(), doc.getState(), doc.getMessage(), doc.getUpdatedAt());
    }

    private void runPipelineTask(String jobId, String projectId, Authentication auth) {
        applySecurityContext(auth);
        ContextStoreService.TokenReservation reservation = null;
        String buildId = null;
        try {
            reservation = pipelineService.reserveTokenBudgetForPipeline(projectId, 1);
            buildId = pipelineService.startBuild(projectId, "SINGLE");

            updateJob(jobId, projectId, "ANALYZING", "Analyzing requirement and generating plan");
            pipelineService.analyze(projectId);

            updateJob(jobId, projectId, "GENERATING", "Generating source files and tests");
            pipelineService.generate(projectId);

            updateJob(jobId, projectId, "TESTING", "Running tests in sandbox");
            Project tested = pipelineService.runTests(projectId);

            if (!tested.isTestsPassed()) {
                updateJob(jobId, projectId, "DEBUGGING", "Running autonomous self-healing debug loop");
                tested = pipelineService.debug(projectId, (phase, msg) -> updateJob(jobId, projectId, phase, msg));
            }

            updateJob(jobId, projectId, "DOCUMENTING", "Generating Markdown documentation");
            pipelineService.generateDocs(projectId);

            updateJob(jobId, projectId, "REVIEWING", "Running AI Reviewer agent");
            pipelineService.review(projectId);

            updateJob(jobId, projectId, "SECURITY_SCANNING", "Running pre-deployment security scan");
            Project scanned = pipelineService.securityScan(projectId);

            if (tested.isTestsPassed() && scanned.isSecurityScanPassed() && hasWebEntrypoint(scanned)) {
                try {
                    updateJob(jobId, projectId, "PREVIEW_STARTING", "Starting isolated live application preview");
                    var prev = pipelineService.startPreview(projectId, null);
                    if (prev.running()) {
                        updateJob(jobId, projectId, "PREVIEW_READY", "Live application preview running (" + prev.mode() + ")");
                    }
                } catch (Exception ignored) {
                    // Non-fatal: keep verified build/test/security results intact
                }
            }

            if (!tested.isTestsPassed()) {
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.FAILED_TESTS);
            }
            String finalState = (tested.isTestsPassed() && scanned.isSecurityScanPassed())
                    ? "READY_FOR_REVIEW"
                    : "COMPLETED_WITH_TEST_FAILURES";
            pipelineService.completeBuild(projectId, buildId, finalState);
            updateJob(jobId, projectId, finalState, "Pipeline finished (" + finalState + ")");
        } catch (TokenBudgetExceededException budgetEx) {
            try {
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.FAILED_BUDGET);
                pipelineService.completeBuild(projectId, buildId, "FAILED_BUDGET");
            } catch (Exception ignored) {}
            updateJob(jobId, projectId, "FAILED_BUDGET", budgetEx.getMessage());
        } catch (Exception e) {
            try {
                Project current = pipelineService.getStatus(projectId);
                boolean hasFiles = current.getFiles() != null && !current.getFiles().isEmpty();
                pipelineService.markProjectStatus(projectId,
                        hasFiles && !current.isTestsPassed()
                                ? com.velqon.model.ProjectStatus.FAILED_TESTS
                                : com.velqon.model.ProjectStatus.FAILED);
                pipelineService.completeBuild(projectId, buildId, "FAILED");
            } catch (Exception ignored) {}
            updateJob(jobId, projectId, "FAILED", "Pipeline failed: " + e.getMessage());
        } finally {
            pipelineService.releaseTokenBudgetReservation(reservation);
            activeProjects.remove(projectId);
            SecurityContextHolder.clearContext();
        }
    }

    private boolean hasWebEntrypoint(Project project) {
        if (project.getFiles() == null) return false;
        return project.getFiles().stream().anyMatch(f -> {
            String p = f.getPath() == null ? "" : f.getPath().toLowerCase();
            String c = f.getContent() == null ? "" : f.getContent();
            return p.endsWith("index.html")
                    || p.equals("package.json")
                    || (p.equals("pom.xml") && c.contains("spring-boot-starter-web"));
        });
    }

    private void runMultiSolutionTask(String jobId, String projectId, Authentication auth, String onlySolutionId) {
        applySecurityContext(auth);
        ContextStoreService.TokenReservation reservation = null;
        String buildId = null;
        try {
            int expectedSolutions = onlySolutionId != null ? 1 : 3;
            reservation = pipelineService.reserveTokenBudgetForPipeline(projectId, expectedSolutions);
            buildId = pipelineService.startBuild(projectId, onlySolutionId != null ? "RETRY" : "MULTI");

            Project project = pipelineService.getStatus(projectId);
            if (project.getAnalysisJson() == null || project.getAnalysisJson().isBlank()) {
                updateJob(jobId, projectId, "ANALYZING", "Analyzing requirement and generating plan");
                project = pipelineService.analyze(projectId);
            }

            project = pipelineService.initSolutions(projectId);
            boolean budgetBlocked = false;
            for (SolutionCandidate sol : project.getSolutions()) {
                if (onlySolutionId != null && !onlySolutionId.equals(sol.getSolutionId())) {
                    continue;
                }
                if (onlySolutionId == null && "COMPLETED".equals(sol.getStatus())) {
                    continue;
                }
                updateJob(jobId, projectId, "SOLUTION_STARTED", sol.getSolutionId() + ": " + sol.getLabel());
                Project updated;
                try {
                    updated = pipelineService.executeSolution(
                            projectId,
                            sol.getSolutionId(),
                            (stage, msg) -> updateJob(jobId, projectId, stage, msg)
                    );
                } catch (TokenBudgetExceededException budgetEx) {
                    budgetBlocked = true;
                    updateJob(jobId, projectId, "FAILED_BUDGET", budgetEx.getMessage());
                    break;
                }
                SolutionCandidate result = updated.getSolutions().stream()
                        .filter(s -> s.getSolutionId().equals(sol.getSolutionId()))
                        .findFirst()
                        .orElse(sol);
                if ("COMPLETED".equals(result.getStatus())) {
                    updateJob(jobId, projectId, "SOLUTION_COMPLETED",
                            result.getSolutionId() + ": testsPassed=" + result.isTestsPassed());
                } else {
                    updateJob(jobId, projectId, "SOLUTION_FAILED",
                            result.getSolutionId() + ": " + result.getErrorMessage());
                }
            }

            Project latest = pipelineService.getStatus(projectId);
            if (latest.getRecommendedSolutionId() != null) {
                pipelineService.selectSolution(projectId, latest.getRecommendedSolutionId());
            }

            boolean anyCompleted = latest.getSolutions().stream()
                    .anyMatch(s -> "COMPLETED".equals(s.getStatus()));
            boolean anyTestsPassed = latest.getSolutions().stream()
                    .anyMatch(s -> "COMPLETED".equals(s.getStatus()) && s.isTestsPassed());
            boolean anyHasFiles = latest.getSolutions().stream()
                    .anyMatch(s -> s.getFiles() != null && !s.getFiles().isEmpty());

            String finalState;
            if (budgetBlocked && !anyCompleted) {
                finalState = "FAILED_BUDGET";
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.FAILED_BUDGET);
            } else if (!anyCompleted && !anyHasFiles) {
                finalState = "FAILED";
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.FAILED);
            } else if (!anyTestsPassed) {
                finalState = "FAILED_TESTS";
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.FAILED_TESTS);
            } else {
                finalState = "MULTI_PIPELINE_COMPLETED";
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.DOCS_GENERATED);
            }
            pipelineService.completeBuild(projectId, buildId, finalState);
            updateJob(jobId, projectId, finalState, "Multi-solution workflow finished (" + finalState + ")");
        } catch (TokenBudgetExceededException budgetEx) {
            try {
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.FAILED_BUDGET);
                pipelineService.completeBuild(projectId, buildId, "FAILED_BUDGET");
            } catch (Exception ignored) {}
            updateJob(jobId, projectId, "FAILED_BUDGET", budgetEx.getMessage());
        } catch (Exception e) {
            try {
                pipelineService.markProjectStatus(projectId, com.velqon.model.ProjectStatus.FAILED);
                pipelineService.completeBuild(projectId, buildId, "FAILED");
            } catch (Exception ignored) {}
            updateJob(jobId, projectId, "FAILED", "Multi-solution pipeline failed: " + e.getMessage());
        } finally {
            pipelineService.releaseTokenBudgetReservation(reservation);
            activeProjects.remove(projectId);
            SecurityContextHolder.clearContext();
        }
    }

    private void applySecurityContext(Authentication auth) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        if (auth != null) {
            context.setAuthentication(auth);
        }
        SecurityContextHolder.setContext(context);
    }

    private synchronized void updateJob(String jobId, String projectId, String phase, String message) {
        jobRepository.findById(jobId).ifPresent(doc -> {
            if (!TERMINAL_STATES.contains(doc.getState())) {
                doc.setState(phase);
                doc.setMessage(message);
                doc.setUpdatedAt(Instant.now());
                jobRepository.save(doc);
            }
        });
        sendEvent(projectId, phase, message);
    }

    public void sendEvent(String projectId, String phase, String message) {
        List<SseEmitter> list = emitters.get(projectId);
        if (list == null || list.isEmpty()) {
            return;
        }
        PipelineEvent event = new PipelineEvent(projectId, phase, message, Instant.now().toString());
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(phase).data(event));
            } catch (IOException e) {
                removeEmitter(projectId, emitter);
            }
        }
    }

    private void removeEmitter(String projectId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.get(projectId);
        if (list != null) {
            list.remove(emitter);
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public record JobStatus(String jobId, String projectId, String state, String message, Instant updatedAt) {}
    public record PipelineEvent(String projectId, String phase, String message, String timestamp) {}
}
