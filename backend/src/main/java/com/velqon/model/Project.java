package com.velqon.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "projects")
public class Project {

    @Id
    private String id;
    private String userId;
    private String name;
    private String requirement;
    private ProjectStatus status = ProjectStatus.CREATED;

    private String analysisJson;
    private String planJson;
    private List<GeneratedFile> files = new ArrayList<>();

    private String testCommand = "mvn test";
    private String lastTestOutput;
    private boolean testsPassed;
    private String testExecutionStatus = "NOT_RUN";
    private int debugAttempts;

    private String documentationMarkdown;
    private String aiReviewJson;
    private boolean securityScanPassed;
    private String securityScanStatus = "NOT_SCANNED";
    private List<String> securityFindings = new ArrayList<>();
    private boolean reviewApproved;
    private String deploymentSummary;

    private List<SolutionCandidate> solutions = new ArrayList<>();
    private String selectedSolutionId;
    private String recommendedSolutionId;
    private ExecutionContext executionContext;
    private List<WorkspaceMessage> conversation = new ArrayList<>();
    private String preferredProvider;
    private String preferredModel;
    private String currentBuildId;
    private List<BuildRecord> builds = new ArrayList<>();
    private QualityGateReport qualityGate = new QualityGateReport();

    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getRequirement() { return requirement; }
    public void setRequirement(String requirement) { this.requirement = requirement; }

    public ProjectStatus getStatus() { return status; }
    public void setStatus(ProjectStatus status) { this.status = status; }

    public String getAnalysisJson() { return analysisJson; }
    public void setAnalysisJson(String analysisJson) { this.analysisJson = analysisJson; }

    public String getPlanJson() { return planJson; }
    public void setPlanJson(String planJson) { this.planJson = planJson; }

    public List<GeneratedFile> getFiles() { return files; }
    public void setFiles(List<GeneratedFile> files) { this.files = files; }

    public String getTestCommand() { return testCommand; }
    public void setTestCommand(String testCommand) { this.testCommand = testCommand; }

    public String getLastTestOutput() { return lastTestOutput; }
    public void setLastTestOutput(String lastTestOutput) { this.lastTestOutput = lastTestOutput; }

    public boolean isTestsPassed() { return testsPassed; }
    public void setTestsPassed(boolean testsPassed) { this.testsPassed = testsPassed; }

    public String getTestExecutionStatus() { return testExecutionStatus; }
    public void setTestExecutionStatus(String testExecutionStatus) { this.testExecutionStatus = testExecutionStatus; }

    public int getDebugAttempts() { return debugAttempts; }
    public void setDebugAttempts(int debugAttempts) { this.debugAttempts = debugAttempts; }

    public String getDocumentationMarkdown() { return documentationMarkdown; }
    public void setDocumentationMarkdown(String documentationMarkdown) { this.documentationMarkdown = documentationMarkdown; }

    public String getAiReviewJson() { return aiReviewJson; }
    public void setAiReviewJson(String aiReviewJson) { this.aiReviewJson = aiReviewJson; }

    public boolean isSecurityScanPassed() { return securityScanPassed; }
    public void setSecurityScanPassed(boolean securityScanPassed) { this.securityScanPassed = securityScanPassed; }

    public String getSecurityScanStatus() { return securityScanStatus; }
    public void setSecurityScanStatus(String securityScanStatus) { this.securityScanStatus = securityScanStatus; }

    public List<String> getSecurityFindings() { return securityFindings; }
    public void setSecurityFindings(List<String> securityFindings) { this.securityFindings = securityFindings; }

    public boolean isReviewApproved() { return reviewApproved; }
    public void setReviewApproved(boolean reviewApproved) { this.reviewApproved = reviewApproved; }

    public String getDeploymentSummary() { return deploymentSummary; }
    public void setDeploymentSummary(String deploymentSummary) { this.deploymentSummary = deploymentSummary; }

    public List<SolutionCandidate> getSolutions() { return solutions; }
    public void setSolutions(List<SolutionCandidate> solutions) { this.solutions = solutions; }

    public String getSelectedSolutionId() { return selectedSolutionId; }
    public void setSelectedSolutionId(String selectedSolutionId) { this.selectedSolutionId = selectedSolutionId; }

    public String getRecommendedSolutionId() { return recommendedSolutionId; }
    public void setRecommendedSolutionId(String recommendedSolutionId) { this.recommendedSolutionId = recommendedSolutionId; }

    public ExecutionContext getExecutionContext() { return executionContext; }
    public void setExecutionContext(ExecutionContext executionContext) { this.executionContext = executionContext; }

    public List<WorkspaceMessage> getConversation() { return conversation; }
    public void setConversation(List<WorkspaceMessage> conversation) { this.conversation = conversation; }

    public String getPreferredProvider() { return preferredProvider; }
    public void setPreferredProvider(String preferredProvider) { this.preferredProvider = preferredProvider; }

    public String getPreferredModel() { return preferredModel; }
    public void setPreferredModel(String preferredModel) { this.preferredModel = preferredModel; }

    public String getCurrentBuildId() { return currentBuildId; }
    public void setCurrentBuildId(String currentBuildId) { this.currentBuildId = currentBuildId; }

    public List<BuildRecord> getBuilds() { return builds; }
    public void setBuilds(List<BuildRecord> builds) { this.builds = builds; }

    public QualityGateReport getQualityGate() {
        if (qualityGate == null) {
            qualityGate = new QualityGateReport();
        }
        return qualityGate;
    }
    public void setQualityGate(QualityGateReport qualityGate) { this.qualityGate = qualityGate; }

    public record BuildRecord(
            String buildId,
            String mode,
            String status,
            List<String> solutionIds,
            int fileCount,
            Instant startedAt,
            Instant completedAt
    ) {}

    public record WorkspaceMessage(
            String role,
            String content,
            String provider,
            String model,
            Instant timestamp,
            List<String> attachedFiles
    ) {}

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
