package com.velqon.model;

import java.util.ArrayList;
import java.util.List;

public class ExecutionContext {

    private int version = 1;
    private String originalPrompt;
    private String parsedRequirementsJson;
    private List<String> projectStructure = new ArrayList<>();
    private List<RetrievedFileRef> retrievedFiles = new ArrayList<>();
    private List<String> dependencies = new ArrayList<>();
    private List<String> retrievalNotes = new ArrayList<>();
    private List<TaskPlanItem> tasks = new ArrayList<>();
    private List<ModelSelectionRecord> modelDecisions = new ArrayList<>();
    private List<RepairAttemptRecord> repairHistory = new ArrayList<>();
    private ClientDeliverable deliverable;

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getOriginalPrompt() { return originalPrompt; }
    public void setOriginalPrompt(String originalPrompt) { this.originalPrompt = originalPrompt; }

    public String getParsedRequirementsJson() { return parsedRequirementsJson; }
    public void setParsedRequirementsJson(String parsedRequirementsJson) { this.parsedRequirementsJson = parsedRequirementsJson; }

    public List<String> getProjectStructure() { return projectStructure; }
    public void setProjectStructure(List<String> projectStructure) { this.projectStructure = projectStructure; }

    public List<RetrievedFileRef> getRetrievedFiles() { return retrievedFiles; }
    public void setRetrievedFiles(List<RetrievedFileRef> retrievedFiles) { this.retrievedFiles = retrievedFiles; }

    public List<String> getDependencies() { return dependencies; }
    public void setDependencies(List<String> dependencies) { this.dependencies = dependencies; }

    public List<String> getRetrievalNotes() { return retrievalNotes; }
    public void setRetrievalNotes(List<String> retrievalNotes) { this.retrievalNotes = retrievalNotes; }

    public List<TaskPlanItem> getTasks() { return tasks; }
    public void setTasks(List<TaskPlanItem> tasks) { this.tasks = tasks; }

    public List<ModelSelectionRecord> getModelDecisions() { return modelDecisions; }
    public void setModelDecisions(List<ModelSelectionRecord> modelDecisions) { this.modelDecisions = modelDecisions; }

    public List<RepairAttemptRecord> getRepairHistory() { return repairHistory; }
    public void setRepairHistory(List<RepairAttemptRecord> repairHistory) { this.repairHistory = repairHistory; }

    public ClientDeliverable getDeliverable() { return deliverable; }
    public void setDeliverable(ClientDeliverable deliverable) { this.deliverable = deliverable; }

    public record RetrievedFileRef(String path, String reason, int sizeBytes) {}

    public record TaskPlanItem(String id, String title, String ownerAgent, String status) {}

    public record ModelSelectionRecord(
            String stage,
            String agentRole,
            String provider,
            String model,
            String reason,
            int inputTokens,
            int outputTokens,
            long latencyMs,
            Double estimatedCostUsd
    ) {}

    public record RepairAttemptRecord(
            String solutionId,
            int attempt,
            String agentRole,
            String originalError,
            String rootCause,
            List<String> filesChanged,
            String testsExecuted,
            boolean passed,
            long durationMs
    ) {}

    public record ClientDeliverable(
            String requirementSummary,
            String architectureSummary,
            List<String> modelsUsed,
            List<String> agentsUsed,
            List<String> filesInspected,
            List<String> filesCreatedOrModified,
            String buildStatus,
            boolean testsPassed,
            int repairsCompleted,
            List<String> securityFindings,
            String reviewSummary,
            List<String> limitations,
            String deploymentInstructions,
            String finalStatus
    ) {}
}
