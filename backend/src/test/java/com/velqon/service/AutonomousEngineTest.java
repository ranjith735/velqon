package com.velqon.service;

import com.velqon.agent.AgentRole;
import com.velqon.config.VelqonProperties;
import com.velqon.llm.LlmClient;
import com.velqon.llm.ModelSelector;
import com.velqon.model.ExecutionContext;
import com.velqon.model.GeneratedFile;
import com.velqon.model.Project;
import com.velqon.model.ProjectStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AutonomousEngineTest {

    @Test
    void contextRetriever_reportsGreenfieldAndExtractsMavenDependencies() {
        ProjectContextRetriever retriever = new ProjectContextRetriever();
        ExecutionContext greenfield = new ExecutionContext();
        retriever.populateContext(greenfield, "Build a cart service", List.of());
        assertTrue(greenfield.getRetrievedFiles().isEmpty());
        assertTrue(greenfield.getRetrievalNotes().get(0).contains("Greenfield"));

        List<GeneratedFile> files = List.of(
                new GeneratedFile("pom.xml", "<project><dependencies><dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>5.11.4</version></dependency></dependencies></project>"),
                new GeneratedFile("src/main/java/CartService.java", "import java.util.List;\nclass CartService {}"),
                new GeneratedFile("README.md", "notes")
        );
        ExecutionContext populated = new ExecutionContext();
        retriever.populateContext(populated, "Implement CartService with JUnit tests", files);
        assertEquals(3, populated.getProjectStructure().size());
        assertEquals(List.of("org.junit.jupiter:junit-jupiter:5.11.4"), populated.getDependencies());
        assertEquals("pom.xml", populated.getRetrievedFiles().get(0).path());
        assertTrue(populated.getRetrievalNotes().get(0).contains("Inspected 3 of 3"));
    }

    @Test
    void modelSelector_usesConfiguredProviderAndRecordsRealTelemetry() {
        VelqonProperties props = new VelqonProperties();
        props.getLlm().setProvider("gemini");
        props.getGemini().setModel("gemini-3.5-flash-lite");

        ModelSelector selector = new ModelSelector(props);
        ModelSelector.SelectionDecision decision = selector.selectFor(AgentRole.ARCHITECT, "ANALYZE", 500);
        assertEquals("gemini", decision.provider());
        assertEquals("gemini-3.5-flash-lite", decision.model());

        ExecutionContext ctx = new ExecutionContext();
        selector.recordDecision(ctx, "ANALYZE", AgentRole.ARCHITECT, decision, new LlmClient.LlmResponse("{}", 120, 45, 310));
        assertEquals(1, ctx.getModelDecisions().size());
        assertEquals(120, ctx.getModelDecisions().get(0).inputTokens());
        assertEquals(45, ctx.getModelDecisions().get(0).outputTokens());
        assertNull(ctx.getModelDecisions().get(0).estimatedCostUsd());
    }

    @Test
    void deliverableBuilder_reflectsRealProjectStateWithoutFakeDeployment() {
        Project p = new Project();
        p.setRequirement("Build a rate limiter");
        p.setStatus(ProjectStatus.GENERATED);
        p.setTestsPassed(true);
        p.setFiles(List.of(new GeneratedFile("pom.xml", "<project/>")));
        p.setAiReviewJson("{\"approved\":true,\"summary\":\"Clean implementation\"}");
        ExecutionContext ctx = new ExecutionContext();
        ctx.getModelDecisions().add(new ExecutionContext.ModelSelectionRecord(
                "ANALYZE", "ARCHITECT", "gemini", "gemini-3.5-flash-lite", "reason", 100, 50, 200, null));
        p.setExecutionContext(ctx);

        DeliverableBuilder builder = new DeliverableBuilder();
        ExecutionContext.ClientDeliverable d = builder.build(p);

        assertEquals("PASSED", d.buildStatus());
        assertEquals("Clean implementation", d.reviewSummary());
        assertEquals(List.of("gemini:gemini-3.5-flash-lite"), d.modelsUsed());
        assertEquals(List.of("pom.xml"), d.filesCreatedOrModified());
        assertTrue(d.limitations().stream().anyMatch(l -> l.contains("not deployed")));
    }
}
