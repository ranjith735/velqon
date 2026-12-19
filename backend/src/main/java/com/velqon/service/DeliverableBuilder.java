package com.velqon.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.model.ExecutionContext;
import com.velqon.model.GeneratedFile;
import com.velqon.model.Project;
import com.velqon.model.ProjectStatus;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Component
public class DeliverableBuilder {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public ExecutionContext.ClientDeliverable build(Project project) {
        ExecutionContext ctx = project.getExecutionContext();

        String reqSummary = extractJsonField(project.getAnalysisJson(), "summary", project.getRequirement());
        String archSummary = project.getPlanJson() != null && !project.getPlanJson().isBlank()
                ? project.getPlanJson()
                : "Architecture plan not yet generated.";

        List<String> modelsUsed = ctx == null ? List.of() : ctx.getModelDecisions().stream()
                .map(d -> d.provider() + ":" + d.model())
                .distinct()
                .toList();

        List<String> agentsUsed = ctx == null ? List.of() : ctx.getModelDecisions().stream()
                .map(ExecutionContext.ModelSelectionRecord::agentRole)
                .distinct()
                .toList();

        List<String> filesInspected = ctx == null ? List.of() : ctx.getRetrievedFiles().stream()
                .map(ExecutionContext.RetrievedFileRef::path)
                .toList();

        List<String> filesCreatedOrModified = project.getFiles() == null ? List.of()
                : project.getFiles().stream().map(GeneratedFile::getPath).filter(Objects::nonNull).toList();

        String buildStatus = project.isTestsPassed()
                ? "PASSED"
                : (project.getLastTestOutput() != null && !project.getLastTestOutput().isBlank() ? "FAILED" : "NOT_RUN");

        int repairsCompleted = ctx == null ? project.getDebugAttempts() : ctx.getRepairHistory().size();

        String reviewSummary = extractJsonField(project.getAiReviewJson(), "summary", "AI review not completed.");

        List<String> limitations = new ArrayList<>();
        if (ctx != null && !ctx.getRetrievalNotes().isEmpty()) {
            limitations.addAll(ctx.getRetrievalNotes());
        }
        if (!project.isTestsPassed()) {
            limitations.add("Tests have not passed; solution requires repair before deployment.");
        }
        if (project.getStatus() != ProjectStatus.DEPLOYED) {
            limitations.add("Package is not deployed to an external runtime; explicit approval is required.");
        }

        String deployInstructions = "Run `" + (project.getTestCommand() == null ? "mvn test" : project.getTestCommand())
                + "` in an isolated Maven/Java 21 environment, review artifacts, and download ZIP or approve deployment.";

        return new ExecutionContext.ClientDeliverable(
                reqSummary,
                archSummary,
                modelsUsed,
                agentsUsed,
                filesInspected,
                filesCreatedOrModified,
                buildStatus,
                project.isTestsPassed(),
                repairsCompleted,
                project.getSecurityFindings() == null ? List.of() : new ArrayList<>(project.getSecurityFindings()),
                reviewSummary,
                limitations,
                deployInstructions,
                project.getStatus() == null ? "CREATED" : project.getStatus().name()
        );
    }

    private String extractJsonField(String json, String field, String fallback) {
        if (json == null || json.isBlank()) {
            return fallback;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node.has(field) && !node.get(field).asText().isBlank()) {
                return node.get(field).asText();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }
}
