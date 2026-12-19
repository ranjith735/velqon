package com.velqon.model;

import java.util.ArrayList;
import java.util.List;

public class SolutionCandidate {

    private String solutionId;
    private String buildId;
    private String strategy;
    private String label;
    private String status = "QUEUED";
    private int retryCount;

    private List<GeneratedFile> files = new ArrayList<>();
    private String testCommand = "mvn test";
    private boolean testsPassed;
    private String testExecutionStatus = "NOT_RUN";
    private String lastTestOutput;
    private int debugAttempts;

    private String documentationMarkdown;
    private String aiReviewJson;
    private Integer codeQualityScore;
    private Integer architectureScore;
    private Integer maintainabilityScore;

    private boolean securityScanPassed;
    private String securityScanStatus = "NOT_SCANNED";
    private List<String> securityFindings = new ArrayList<>();

    private Double coveragePercent;
    private long latencyMs;
    private int inputTokens;
    private int outputTokens;
    private String errorMessage;

    public String getSolutionId() { return solutionId; }
    public void setSolutionId(String solutionId) { this.solutionId = solutionId; }

    public String getBuildId() { return buildId; }
    public void setBuildId(String buildId) { this.buildId = buildId; }

    public int getRetryCount() { return retryCount; }
    public void setRetryCount(int retryCount) { this.retryCount = retryCount; }

    public String getStrategy() { return strategy; }
    public void setStrategy(String strategy) { this.strategy = strategy; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public List<GeneratedFile> getFiles() { return files; }
    public void setFiles(List<GeneratedFile> files) { this.files = files; }

    public String getTestCommand() { return testCommand; }
    public void setTestCommand(String testCommand) { this.testCommand = testCommand; }

    public boolean isTestsPassed() { return testsPassed; }
    public void setTestsPassed(boolean testsPassed) { this.testsPassed = testsPassed; }

    public String getTestExecutionStatus() { return testExecutionStatus; }
    public void setTestExecutionStatus(String testExecutionStatus) { this.testExecutionStatus = testExecutionStatus; }

    public String getLastTestOutput() { return lastTestOutput; }
    public void setLastTestOutput(String lastTestOutput) { this.lastTestOutput = lastTestOutput; }

    public int getDebugAttempts() { return debugAttempts; }
    public void setDebugAttempts(int debugAttempts) { this.debugAttempts = debugAttempts; }

    public String getDocumentationMarkdown() { return documentationMarkdown; }
    public void setDocumentationMarkdown(String documentationMarkdown) { this.documentationMarkdown = documentationMarkdown; }

    public String getAiReviewJson() { return aiReviewJson; }
    public void setAiReviewJson(String aiReviewJson) { this.aiReviewJson = aiReviewJson; }

    public Integer getCodeQualityScore() { return codeQualityScore; }
    public void setCodeQualityScore(Integer codeQualityScore) { this.codeQualityScore = codeQualityScore; }

    public Integer getArchitectureScore() { return architectureScore; }
    public void setArchitectureScore(Integer architectureScore) { this.architectureScore = architectureScore; }

    public Integer getMaintainabilityScore() { return maintainabilityScore; }
    public void setMaintainabilityScore(Integer maintainabilityScore) { this.maintainabilityScore = maintainabilityScore; }

    public boolean isSecurityScanPassed() { return securityScanPassed; }
    public void setSecurityScanPassed(boolean securityScanPassed) { this.securityScanPassed = securityScanPassed; }

    public String getSecurityScanStatus() { return securityScanStatus; }
    public void setSecurityScanStatus(String securityScanStatus) { this.securityScanStatus = securityScanStatus; }

    public List<String> getSecurityFindings() { return securityFindings; }
    public void setSecurityFindings(List<String> securityFindings) { this.securityFindings = securityFindings; }

    public Double getCoveragePercent() { return coveragePercent; }
    public void setCoveragePercent(Double coveragePercent) { this.coveragePercent = coveragePercent; }

    public long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(long latencyMs) { this.latencyMs = latencyMs; }

    public int getInputTokens() { return inputTokens; }
    public void setInputTokens(int inputTokens) { this.inputTokens = inputTokens; }

    public int getOutputTokens() { return outputTokens; }
    public void setOutputTokens(int outputTokens) { this.outputTokens = outputTokens; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
}
