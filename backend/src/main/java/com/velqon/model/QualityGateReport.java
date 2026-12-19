package com.velqon.model;

import java.time.Instant;

/**
 * Explicit quality-gate status across backend, frontend, and integration checks.
 * Allowed statuses: NOT_RUN, RUNNING, PASSED, FAILED, BLOCKED, NOT_CONFIGURED.
 */
public class QualityGateReport {

    private String backendBuild = "NOT_RUN";
    private String backendTests = "NOT_RUN";
    private String frontendBuild = "NOT_RUN";
    private String integrationPreview = "NOT_RUN";
    private String securityScan = "NOT_RUN";
    private String deployment = "NOT_CONFIGURED";
    private Instant updatedAt = Instant.now();

    public String getBackendBuild() { return backendBuild; }
    public void setBackendBuild(String backendBuild) { this.backendBuild = backendBuild; }

    public String getBackendTests() { return backendTests; }
    public void setBackendTests(String backendTests) { this.backendTests = backendTests; }

    public String getFrontendBuild() { return frontendBuild; }
    public void setFrontendBuild(String frontendBuild) { this.frontendBuild = frontendBuild; }

    public String getIntegrationPreview() { return integrationPreview; }
    public void setIntegrationPreview(String integrationPreview) { this.integrationPreview = integrationPreview; }

    public String getSecurityScan() { return securityScan; }
    public void setSecurityScan(String securityScan) { this.securityScan = securityScan; }

    public String getDeployment() { return deployment; }
    public void setDeployment(String deployment) { this.deployment = deployment; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
