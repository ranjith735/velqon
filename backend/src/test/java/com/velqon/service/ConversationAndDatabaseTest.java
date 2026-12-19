package com.velqon.service;

import com.velqon.agent.AgentRole;
import com.velqon.agent.AgentRouter;
import com.velqon.llm.LlmClient;
import com.velqon.llm.ModelSelector;
import com.velqon.model.ConversationDocument;
import com.velqon.model.GeneratedFile;
import com.velqon.repository.ConversationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ConversationAndDatabaseTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, "pw", List.of()));
    }

    private ConversationRepository inMemoryBackedRepo(Map<String, ConversationDocument> store) {
        ConversationRepository repo = mock(ConversationRepository.class);
        when(repo.save(any(ConversationDocument.class))).thenAnswer(inv -> {
            ConversationDocument doc = inv.getArgument(0);
            store.put(doc.getId(), doc);
            return doc;
        });
        when(repo.findByOwnerUsernameOrderByUpdatedAtDesc(anyString())).thenAnswer(inv -> {
            String owner = inv.getArgument(0);
            return store.values().stream()
                    .filter(c -> owner.equals(c.getOwnerUsername()))
                    .sorted(Comparator.comparing(ConversationDocument::getUpdatedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
        });
        when(repo.findByIdAndOwnerUsername(anyString(), anyString())).thenAnswer(inv -> {
            String id = inv.getArgument(0);
            String owner = inv.getArgument(1);
            ConversationDocument doc = store.get(id);
            if (doc != null && owner.equals(doc.getOwnerUsername())) {
                return Optional.of(doc);
            }
            return Optional.empty();
        });
        doAnswer(inv -> {
            ConversationDocument doc = inv.getArgument(0);
            store.remove(doc.getId());
            return null;
        }).when(repo).delete(any(ConversationDocument.class));
        return repo;
    }

    private ConversationService newService(ConversationRepository repo, QuotaAndSubscriptionService quotaService) {
        PipelineService pipelineService = mock(PipelineService.class);
        ProjectContextRetriever contextRetriever = new ProjectContextRetriever();
        AgentRouter agentRouter = mock(AgentRouter.class);
        ModelSelector modelSelector = mock(ModelSelector.class);
        when(modelSelector.selectFor(eq(AgentRole.ARCHITECT), eq("CONVERSATION"), anyInt()))
                .thenReturn(new ModelSelector.SelectionDecision("gemini", "gemini-2.5-flash", "configured"));
        when(agentRouter.runAs(eq(AgentRole.ARCHITECT), anyString()))
                .thenReturn(new LlmClient.LlmResponse("Test assistant reply", 12, 24, 45L));
        return new ConversationService(repo, pipelineService, contextRetriever, agentRouter, modelSelector, quotaService);
    }

    @Test
    void conversationPersistsAcrossServiceRestartAndEnforcesOwnership() {
        Map<String, ConversationDocument> store = new ConcurrentHashMap<>();
        ConversationRepository repo = inMemoryBackedRepo(store);
        QuotaAndSubscriptionService quota = mock(QuotaAndSubscriptionService.class);
        ConversationService service1 = newService(repo, quota);

        authenticateAs("alice");
        ConversationDocument created = service1.sendMessage(null, null, "Design a REST API for orders", List.of());
        assertNotNull(created.getId());
        assertEquals("alice", created.getOwnerUsername());
        assertEquals(2, created.getMessages().size());
        verify(quota, times(1)).consumeExecutionCredit(eq("alice"), eq(created.getId()), eq("CONVERSATION"));

        // Simulate backend restart by reconstructing ConversationService with same repository store
        ConversationService service2 = newService(repo, quota);
        ConversationDocument reloaded = service2.get(created.getId());
        assertEquals(created.getId(), reloaded.getId());
        assertEquals(2, reloaded.getMessages().size());

        // Continue conversation
        ConversationDocument continued = service2.sendMessage(created.getId(), null, "Add pagination", List.of());
        assertEquals(4, continued.getMessages().size());

        // Cross-user access must fail
        authenticateAs("bob");
        assertThrows(IllegalArgumentException.class, () -> service2.get(created.getId()));
        assertThrows(IllegalArgumentException.class, () -> service2.archive(created.getId(), true));
        assertThrows(IllegalArgumentException.class, () -> service2.delete(created.getId()));

        // Unauthenticated access must fail
        SecurityContextHolder.clearContext();
        assertThrows(IllegalArgumentException.class, () -> service2.list(null, false, null, 0, 10));
    }

    @Test
    void conversationSearchArchivePaginationAndDeleteWork() {
        Map<String, ConversationDocument> store = new ConcurrentHashMap<>();
        ConversationRepository repo = inMemoryBackedRepo(store);
        QuotaAndSubscriptionService quota = mock(QuotaAndSubscriptionService.class);
        ConversationService service = newService(repo, quota);

        authenticateAs("alice");
        ConversationDocument c1 = service.sendMessage(null, null, "Kafka consumer retry pattern", List.of());
        ConversationDocument c2 = service.sendMessage(null, null, "PostgreSQL index tuning", List.of());
        ConversationDocument c3 = service.sendMessage(null, null, "Spring Security JWT filter", List.of());

        ConversationService.ConversationPage searchPage = service.list(null, false, "postgresql", 0, 10);
        assertEquals(1, searchPage.total());
        assertEquals(c2.getId(), searchPage.items().get(0).getId());

        ConversationService.ConversationPage paged = service.list(null, false, null, 0, 2);
        assertEquals(3, paged.total());
        assertEquals(2, paged.items().size());

        service.archive(c1.getId(), true);
        assertEquals(2, service.list(null, false, null, 0, 10).total());
        assertEquals(1, service.list(null, true, null, 0, 10).total());

        service.delete(c3.getId());
        assertThrows(IllegalArgumentException.class, () -> service.get(c3.getId()));
    }

    @Test
    void databaseIntelligenceDetectsSqlAndNoSqlWithoutLiveConnection() {
        DatabaseIntelligenceService dbService = new DatabaseIntelligenceService();

        List<GeneratedFile> sqlProject = List.of(
                new GeneratedFile("pom.xml",
                        "<dependencies><dependency>postgresql</dependency>"
                                + "<dependency>spring-boot-starter-data-jpa</dependency>"
                                + "<dependency>flyway-core</dependency></dependencies>"),
                new GeneratedFile("src/main/resources/db/migration/V1__init.sql", "CREATE TABLE orders (id INT);"),
                new GeneratedFile("src/main/java/com/acme/OrderEntity.java",
                        "@Entity @Table(name = \"orders\") public class OrderEntity { @ManyToOne private User user; }")
        );

        DatabaseIntelligenceService.DatabaseReport sqlReport = dbService.inspectProject(sqlProject);
        assertFalse(sqlReport.liveConnectionActive());
        assertTrue(sqlReport.detectedTechnologies().contains("PostgreSQL (SQL)"));
        assertTrue(sqlReport.ormAndMigrationTools().contains("Spring Data JPA / Hibernate"));
        assertTrue(sqlReport.ormAndMigrationTools().contains("Flyway"));
        assertEquals(1, sqlReport.migrationFiles().size());
        assertTrue(sqlReport.detectedEntitiesOrCollections().get(0).contains("OrderEntity -> table:orders (relational FK)"));

        List<GeneratedFile> mongoProject = List.of(
                new GeneratedFile("pom.xml", "<dependency>spring-boot-starter-data-mongodb</dependency>"),
                new GeneratedFile("src/main/java/com/acme/AuditDoc.java",
                        "@Document(collection = \"audits\") public class AuditDoc {}")
        );
        DatabaseIntelligenceService.DatabaseReport mongoReport = dbService.inspectProject(mongoProject);
        assertFalse(mongoReport.liveConnectionActive());
        assertTrue(mongoReport.detectedTechnologies().contains("MongoDB (NoSQL)"));
        assertTrue(mongoReport.detectedEntitiesOrCollections().get(0).contains("AuditDoc -> collection:audits"));

        DatabaseIntelligenceService.DatabaseReport emptyReport = dbService.inspectProject(List.of());
        assertFalse(emptyReport.liveConnectionActive());
        assertEquals("NOT_CONFIGURED", emptyReport.connectionStatus());
        assertTrue(emptyReport.detectedTechnologies().isEmpty());
        assertFalse(emptyReport.recommendations().isEmpty());

        DatabaseIntelligenceService.LiveTargets badTargets = new DatabaseIntelligenceService.LiveTargets(
                "jdbc:postgresql://127.0.0.1:1/nonexistent", "secretUser", "secretPass123",
                null, null, null, null, null);
        DatabaseIntelligenceService.DatabaseReport failedReport = dbService.inspectProject(sqlProject, badTargets);
        assertFalse(failedReport.liveConnectionActive());
        assertEquals("CONNECTION_FAILED", failedReport.connectionStatus());
        assertFalse(failedReport.liveSchemas().isEmpty());
        assertFalse(failedReport.liveSchemas().get(0).statusMessage().contains("secretPass123"));
    }
}
