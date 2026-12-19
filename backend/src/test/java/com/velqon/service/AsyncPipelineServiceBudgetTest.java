package com.velqon.service;

import com.velqon.model.Project;
import com.velqon.model.ProjectStatus;
import com.velqon.repository.PipelineJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AsyncPipelineServiceBudgetTest {

    @Test
    void multiSolution_budgetExhaustedMarksFailedBudgetWithoutFanOut() throws Exception {
        PipelineService pipelineService = mock(PipelineService.class);
        PipelineJobRepository jobRepo = mock(PipelineJobRepository.class);
        when(jobRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Project p = new Project();
        p.setId("p-budget");
        when(pipelineService.getStatus("p-budget")).thenReturn(p);
        when(pipelineService.reserveTokenBudgetForPipeline("p-budget", 3))
                .thenThrow(new TokenBudgetExceededException(100_000, 0, 100_000, 18_000, "2026-12-20T00:00:00+05:30", "at 00:00 IST"));

        AsyncPipelineService async = new AsyncPipelineService(pipelineService, jobRepo);
        var auth = new UsernamePasswordAuthenticationToken("alice", null, List.of());
        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            async.enqueueMultiSolution("p-budget");
            Thread.sleep(400);
        } finally {
            SecurityContextHolder.clearContext();
        }

        verify(pipelineService, never()).initSolutions("p-budget");
        verify(pipelineService, never()).executeSolution(eq("p-budget"), any(), any());
        verify(pipelineService, atLeastOnce()).markProjectStatus("p-budget", ProjectStatus.FAILED_BUDGET);
    }

    @Test
    void singlePipeline_generationFailureMarksProjectFailedNotAnalyzed() throws Exception {
        PipelineService pipelineService = mock(PipelineService.class);
        PipelineJobRepository jobRepo = mock(PipelineJobRepository.class);
        when(jobRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Project analyzed = new Project();
        analyzed.setId("p-fail");
        analyzed.setStatus(ProjectStatus.ANALYZED);
        analyzed.setFiles(List.of());
        when(pipelineService.getStatus("p-fail")).thenReturn(analyzed);
        when(pipelineService.reserveTokenBudgetForPipeline("p-fail", 1))
                .thenReturn(new ContextStoreService.TokenReservation("r1", "u1", 6000));
        when(pipelineService.startBuild("p-fail", "SINGLE")).thenReturn("bld-1");
        when(pipelineService.analyze("p-fail")).thenReturn(analyzed);
        when(pipelineService.generate("p-fail")).thenThrow(new IllegalStateException("Gemini API returned empty parts"));

        AsyncPipelineService async = new AsyncPipelineService(pipelineService, jobRepo);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("alice", null, List.of()));
        try {
            async.enqueueFullPipeline("p-fail");
            Thread.sleep(400);
        } finally {
            SecurityContextHolder.clearContext();
        }

        verify(pipelineService, atLeastOnce()).markProjectStatus("p-fail", ProjectStatus.FAILED);
        verify(pipelineService, atLeastOnce()).releaseTokenBudgetReservation(any());
    }
}
