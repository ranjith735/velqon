package com.velqon.service;

import com.velqon.model.PipelineJobDocument;
import com.velqon.model.Project;
import com.velqon.model.SolutionCandidate;
import com.velqon.repository.PipelineJobRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AsyncPipelineServiceTest {

    @Mock
    private PipelineService pipelineService;

    private static PipelineJobRepository inMemoryRepo(Map<String, PipelineJobDocument> store) {
        return (PipelineJobRepository) Proxy.newProxyInstance(
                PipelineJobRepository.class.getClassLoader(),
                new Class<?>[]{PipelineJobRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        PipelineJobDocument doc = (PipelineJobDocument) args[0];
                        PipelineJobDocument copy = copyOf(doc);
                        store.put(copy.getJobId(), copy);
                        yield copyOf(copy);
                    }
                    case "findById" -> Optional.ofNullable(store.get(args[0])).map(AsyncPipelineServiceTest::copyOf);
                    case "findByJobIdAndOwnerUsername" -> {
                        String jobId = (String) args[0];
                        String owner = (String) args[1];
                        PipelineJobDocument doc = store.get(jobId);
                        yield (doc != null && owner != null && owner.equals(doc.getOwnerUsername()))
                                ? Optional.of(copyOf(doc))
                                : Optional.empty();
                    }
                    case "existsByProjectIdAndStateIn" -> {
                        String pid = (String) args[0];
                        Collection<?> states = (Collection<?>) args[1];
                        yield store.values().stream()
                                .anyMatch(d -> pid.equals(d.getProjectId()) && states.contains(d.getState()));
                    }
                    case "findByStateIn" -> {
                        Collection<?> states = (Collection<?>) args[0];
                        yield store.values().stream()
                                .filter(d -> states.contains(d.getState()))
                                .map(AsyncPipelineServiceTest::copyOf)
                                .toList();
                    }
                    default -> throw new UnsupportedOperationException("Unimplemented repo method: " + method.getName());
                }
        );
    }

    private static PipelineJobDocument copyOf(PipelineJobDocument src) {
        PipelineJobDocument d = new PipelineJobDocument();
        d.setJobId(src.getJobId());
        d.setProjectId(src.getProjectId());
        d.setOwnerUsername(src.getOwnerUsername());
        d.setState(src.getState());
        d.setMessage(src.getMessage());
        d.setCreatedAt(src.getCreatedAt());
        d.setUpdatedAt(src.getUpdatedAt());
        d.setVersion(src.getVersion());
        return d;
    }

    @Test
    void enqueueFullPipeline_runsAllPhasesAsynchronouslyAndPersistsOwnership() throws Exception {
        Map<String, PipelineJobDocument> db = new ConcurrentHashMap<>();
        PipelineJobRepository repo = inMemoryRepo(db);

        Project p = new Project();
        p.setId("p-async");
        p.setTestsPassed(true);
        p.setSecurityScanPassed(true);

        AtomicReference<String> threadAuthName = new AtomicReference<>();
        when(pipelineService.getStatus("p-async")).thenReturn(p);
        when(pipelineService.analyze("p-async")).thenAnswer(inv -> {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            threadAuthName.set(auth == null ? null : auth.getName());
            return p;
        });
        when(pipelineService.generate("p-async")).thenReturn(p);
        when(pipelineService.runTests("p-async")).thenReturn(p);
        when(pipelineService.generateDocs("p-async")).thenReturn(p);
        when(pipelineService.review("p-async")).thenReturn(p);
        when(pipelineService.securityScan("p-async")).thenReturn(p);

        AsyncPipelineService asyncService = new AsyncPipelineService(pipelineService, repo);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("ranjith", null, List.of())
        );
        try {
            SseEmitter emitter = asyncService.subscribe("p-async");
            assertNotNull(emitter);

            AsyncPipelineService.JobStatus queued = asyncService.enqueueFullPipeline("p-async");
            assertEquals("QUEUED", queued.state());
            assertEquals("p-async", queued.projectId());
            assertEquals("ranjith", db.get(queued.jobId()).getOwnerUsername());

            long deadline = System.currentTimeMillis() + 3000;
            AsyncPipelineService.JobStatus current = asyncService.getJobStatus(queued.jobId());
            while (!"READY_FOR_REVIEW".equals(current.state()) && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
                current = asyncService.getJobStatus(queued.jobId());
            }

            assertEquals("READY_FOR_REVIEW", current.state());
            assertEquals("ranjith", threadAuthName.get());
            assertEquals("READY_FOR_REVIEW", db.get(queued.jobId()).getState());
            verify(pipelineService).analyze("p-async");
            verify(pipelineService).securityScan("p-async");

            // Simulate backend restart: new AsyncPipelineService instance sharing only MongoDB repo
            AsyncPipelineService restartedService = new AsyncPipelineService(pipelineService, repo);
            restartedService.recoverInterruptedJobs();
            try {
                AsyncPipelineService.JobStatus afterRestart = restartedService.getJobStatus(queued.jobId());
                assertEquals("READY_FOR_REVIEW", afterRestart.state());

                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken("other-user", null, List.of())
                );
                assertThrows(IllegalArgumentException.class, () -> restartedService.getJobStatus(queued.jobId()));
            } finally {
                restartedService.shutdown();
            }
        } finally {
            SecurityContextHolder.clearContext();
            asyncService.shutdown();
        }
    }

    @Test
    void enqueueMultiSolution_preservesCompletedWhenOneFailsAndRejectsDuplicates() throws Exception {
        Map<String, PipelineJobDocument> db = new ConcurrentHashMap<>();
        PipelineJobRepository repo = inMemoryRepo(db);

        Project p = new Project();
        p.setId("p-multi");
        p.setAnalysisJson("{\"summary\":\"ok\",\"plan\":[\"1\"]}");
        SolutionCandidate sA = new SolutionCandidate();
        sA.setSolutionId("sol-a");
        sA.setLabel("Solution A");
        sA.setStatus("COMPLETED");
        sA.setTestsPassed(true);
        SolutionCandidate sB = new SolutionCandidate();
        sB.setSolutionId("sol-b");
        sB.setLabel("Solution B");
        sB.setStatus("FAILED");
        sB.setErrorMessage("503 UNAVAILABLE");
        p.setSolutions(List.of(sA, sB));
        p.setRecommendedSolutionId("sol-a");

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        when(pipelineService.getStatus("p-multi")).thenReturn(p);
        when(pipelineService.initSolutions("p-multi")).thenReturn(p);
        when(pipelineService.executeSolution(eq("p-multi"), eq("sol-b"), any())).thenAnswer(inv -> {
            started.countDown();
            release.await(2, TimeUnit.SECONDS);
            return p;
        });

        AsyncPipelineService asyncService = new AsyncPipelineService(pipelineService, repo);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("ranjith", null, List.of())
        );
        try {
            AsyncPipelineService.JobStatus job = asyncService.enqueueMultiSolution("p-multi");
            assertTrue(started.await(2, TimeUnit.SECONDS));

            assertThrows(IllegalStateException.class, () -> asyncService.enqueueMultiSolution("p-multi"));

            release.countDown();
            long deadline = System.currentTimeMillis() + 3000;
            AsyncPipelineService.JobStatus st = asyncService.getJobStatus(job.jobId());
            while (!"MULTI_PIPELINE_COMPLETED".equals(st.state()) && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
                st = asyncService.getJobStatus(job.jobId());
            }
            assertEquals("MULTI_PIPELINE_COMPLETED", st.state());
            verify(pipelineService, never()).executeSolution(eq("p-multi"), eq("sol-a"), any());
            verify(pipelineService).executeSolution(eq("p-multi"), eq("sol-b"), any());
            verify(pipelineService).selectSolution("p-multi", "sol-a");

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("other-user", null, List.of())
            );
            assertThrows(IllegalArgumentException.class, () -> asyncService.getJobStatus(job.jobId()));

            SecurityContextHolder.clearContext();
            assertThrows(IllegalArgumentException.class, () -> asyncService.getJobStatus(job.jobId()));
            assertThrows(IllegalArgumentException.class, () -> asyncService.getJobStatus("missing-job-id"));
        } finally {
            SecurityContextHolder.clearContext();
            asyncService.shutdown();
        }
    }

    @Test
    void recoverInterruptedJobs_marksInFlightJobsInterruptedAndFailsClosedOnMissingOwner() {
        Map<String, PipelineJobDocument> db = new ConcurrentHashMap<>();
        PipelineJobDocument stale = new PipelineJobDocument();
        stale.setJobId("job-inflight");
        stale.setProjectId("p-1");
        stale.setOwnerUsername("alice");
        stale.setState("ANALYZING");
        stale.setMessage("Analyzing");
        stale.setUpdatedAt(Instant.now());
        db.put(stale.getJobId(), stale);

        PipelineJobDocument legacyNoOwner = new PipelineJobDocument();
        legacyNoOwner.setJobId("job-no-owner");
        legacyNoOwner.setProjectId("p-2");
        legacyNoOwner.setOwnerUsername(null);
        legacyNoOwner.setState("READY_FOR_REVIEW");
        db.put(legacyNoOwner.getJobId(), legacyNoOwner);

        AsyncPipelineService service = new AsyncPipelineService(pipelineService, inMemoryRepo(db));
        try {
            service.recoverInterruptedJobs();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("alice", null, List.of())
            );
            AsyncPipelineService.JobStatus recovered = service.getJobStatus("job-inflight");
            assertEquals("INTERRUPTED", recovered.state());
            assertTrue(recovered.message().contains("restart"));

            // Legacy job with null owner must fail closed
            assertThrows(IllegalArgumentException.class, () -> service.getJobStatus("job-no-owner"));

            // Unauthorized SSE subscription must fail closed via pipelineService.getStatus
            when(pipelineService.getStatus("p-other")).thenThrow(new IllegalArgumentException("Access denied"));
            assertThrows(IllegalArgumentException.class, () -> service.subscribe("p-other"));
        } finally {
            SecurityContextHolder.clearContext();
            service.shutdown();
        }
    }
}
