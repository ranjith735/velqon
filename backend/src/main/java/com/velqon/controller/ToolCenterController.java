package com.velqon.controller;

import com.velqon.model.ExecutionContext;
import com.velqon.model.Project;
import com.velqon.service.DatabaseIntelligenceService;
import com.velqon.service.PipelineService;
import com.velqon.service.ProjectContextRetriever;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tools")
public class ToolCenterController {

    private final PipelineService pipelineService;
    private final ProjectContextRetriever contextRetriever;
    private final DatabaseIntelligenceService databaseIntelligenceService;

    public ToolCenterController(PipelineService pipelineService,
                                ProjectContextRetriever contextRetriever,
                                DatabaseIntelligenceService databaseIntelligenceService) {
        this.pipelineService = pipelineService;
        this.contextRetriever = contextRetriever;
        this.databaseIntelligenceService = databaseIntelligenceService;
    }

    @GetMapping("/catalog")
    public List<ToolCategory> catalog() {
        return List.of(
                new ToolCategory("development", "Development", List.of(
                        new ToolItem("code-gen", "Code Generation & Scaffolding", "AVAILABLE", "Autonomous Java 21 / Maven generation via CODER agent"),
                        new ToolItem("dep-analysis", "Dependency & Import Analysis", "AVAILABLE", "Real pom.xml & import scanning via ProjectContextRetriever"),
                        new ToolItem("database-intelligence", "Database & ORM Intelligence", "AVAILABLE", "Detects SQL/NoSQL drivers, JPA/MongoDB entities, and migrations"),
                        new ToolItem("docs-gen", "Documentation Generation", "AVAILABLE", "Markdown technical docs via ARCHITECT agent")
                )),
                new ToolCategory("testing", "Testing", List.of(
                        new ToolItem("sandbox-junit", "Isolated Maven & JUnit 5 Runner", "AVAILABLE", "Executes offline in non-root sandbox container"),
                        new ToolItem("jacoco-cov", "JaCoCo Coverage Reporting", "AVAILABLE", "Parses real jacoco.csv line coverage when present")
                )),
                new ToolCategory("debugging", "Debugging", List.of(
                        new ToolItem("auto-repair", "Automated Root-Cause Repair Loop", "AVAILABLE", "TargetedDebugHelper + CODER/TESTER repair & retest")
                )),
                new ToolCategory("quality", "Code Quality & Security", List.of(
                        new ToolItem("security-scan", "Static Secret & Dangerous-API Scan", "AVAILABLE", "SecurityScanner pre-deployment checks"),
                        new ToolItem("ai-review", "AI Code Review Gate", "AVAILABLE", "Structured JSON review & approval check"),
                        new ToolItem("gitleaks", "Gitleaks Secret Scanner", "NOT_CONFIGURED", "Gitleaks binary not installed in sandbox"),
                        new ToolItem("semgrep", "Semgrep SAST Scanner", "NOT_CONFIGURED", "Semgrep CLI not installed in sandbox"),
                        new ToolItem("cve-scan", "Dependency CVE Scanner (OWASP / Trivy)", "NOT_CONFIGURED", "Requires OWASP Dependency-Check or Trivy in sandbox")
                )),
                new ToolCategory("devops", "DevOps & Production", List.of(
                        new ToolItem("deliverable", "Client Deliverable Synthesis", "AVAILABLE", "DeliverableBuilder handoff & verification summary"),
                        new ToolItem("ci-cd", "CI/CD Workflow Sync", "NOT_CONFIGURED", "Configure GitHub Actions / GitLab CI token")
                )),
                new ToolCategory("deployment", "Deployment", List.of(
                        new ToolItem("zip-export", "Verified ZIP Package Export", "AVAILABLE", "Downloads verified project & documentation archive"),
                        new ToolItem("git-push", "Git Repository Push / PR", "NOT_CONFIGURED", "Configure Git credentials & target remote"),
                        new ToolItem("cloud-deploy", "Cloud Runtime Deployment & Rollback", "NOT_CONFIGURED", "Configure Kubernetes / cloud deploy credentials")
                ))
        );
    }

    @PostMapping("/projects/{id}/security-scan")
    public Project runSecurityScan(@PathVariable String id) {
        return pipelineService.securityScan(id);
    }

    @PostMapping("/projects/{id}/analyze-dependencies")
    public Map<String, Object> analyzeDependencies(@PathVariable String id) {
        Project project = pipelineService.getStatus(id);
        ExecutionContext ctx = new ExecutionContext();
        contextRetriever.populateContext(ctx, project.getRequirement(), project.getFiles());
        return Map.of(
                "projectId", project.getId(),
                "dependencies", ctx.getDependencies(),
                "retrievedFiles", ctx.getRetrievedFiles(),
                "retrievalNotes", ctx.getRetrievalNotes()
        );
    }

    @PostMapping("/projects/{id}/analyze-database")
    public DatabaseIntelligenceService.DatabaseReport analyzeDatabase(@PathVariable String id) {
        Project project = pipelineService.getStatus(id);
        return databaseIntelligenceService.inspectProject(project.getFiles());
    }

    public record ToolCategory(String id, String name, List<ToolItem> tools) {}
    public record ToolItem(String id, String name, String status, String description) {}
}
