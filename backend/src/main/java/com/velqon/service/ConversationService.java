package com.velqon.service;

import com.velqon.agent.AgentRole;
import com.velqon.agent.AgentRouter;
import com.velqon.llm.LlmClient;
import com.velqon.llm.ModelSelector;
import com.velqon.model.ConversationDocument;
import com.velqon.model.ExecutionContext;
import com.velqon.model.GeneratedFile;
import com.velqon.model.Project;
import com.velqon.repository.ConversationRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final PipelineService pipelineService;
    private final ProjectContextRetriever contextRetriever;
    private final AgentRouter agentRouter;
    private final ModelSelector modelSelector;
    private final QuotaAndSubscriptionService quotaService;

    public ConversationService(
            ConversationRepository conversationRepository,
            PipelineService pipelineService,
            ProjectContextRetriever contextRetriever,
            AgentRouter agentRouter,
            ModelSelector modelSelector,
            QuotaAndSubscriptionService quotaService
    ) {
        this.conversationRepository = conversationRepository;
        this.pipelineService = pipelineService;
        this.contextRetriever = contextRetriever;
        this.agentRouter = agentRouter;
        this.modelSelector = modelSelector;
        this.quotaService = quotaService;
    }

    public ConversationPage list(String projectId, Boolean archived, String query, int page, int size) {
        String owner = requireAuthenticatedUsername();
        List<ConversationDocument> all = conversationRepository.findByOwnerUsernameOrderByUpdatedAtDesc(owner);

        String qLower = (query == null || query.isBlank()) ? null : query.trim().toLowerCase(Locale.ROOT);
        boolean wantArchived = archived != null && archived;

        List<ConversationDocument> filtered = all.stream()
                .filter(c -> c.isArchived() == wantArchived)
                .filter(c -> projectId == null || projectId.isBlank() || projectId.equals(c.getProjectId()))
                .filter(c -> matchesQuery(c, qLower))
                .toList();

        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));
        int from = Math.min(safePage * safeSize, filtered.size());
        int to = Math.min(from + safeSize, filtered.size());
        return new ConversationPage(filtered.subList(from, to), filtered.size(), safePage, safeSize);
    }

    public ConversationDocument get(String id) {
        String owner = requireAuthenticatedUsername();
        return conversationRepository.findByIdAndOwnerUsername(id, owner)
                .orElseThrow(() -> new IllegalArgumentException("Conversation not found: " + id));
    }

    public ConversationDocument archive(String id, boolean archived) {
        ConversationDocument doc = get(id);
        doc.setArchived(archived);
        doc.setUpdatedAt(Instant.now());
        return conversationRepository.save(doc);
    }

    public void delete(String id) {
        ConversationDocument doc = get(id);
        conversationRepository.delete(doc);
    }

    public ConversationDocument sendMessage(
            String conversationId,
            String projectId,
            String message,
            List<GeneratedFile> attachedFiles
    ) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Message must not be blank.");
        }
        String owner = requireAuthenticatedUsername();

        ConversationDocument doc;
        if (conversationId != null && !conversationId.isBlank()) {
            doc = get(conversationId);
        } else {
            doc = new ConversationDocument();
            doc.setId(UUID.randomUUID().toString());
            doc.setOwnerUsername(owner);
            doc.setProjectId((projectId == null || projectId.isBlank()) ? null : projectId.trim());
            String trimmed = message.trim();
            doc.setTitle(trimmed.length() > 64 ? trimmed.substring(0, 64) + "..." : trimmed);
        }

        Project project = null;
        if (doc.getProjectId() != null && !doc.getProjectId().isBlank()) {
            project = pipelineService.getStatus(doc.getProjectId());
        }

        quotaService.consumeExecutionCredit(owner, doc.getProjectId() == null ? doc.getId() : doc.getProjectId(), "CONVERSATION");

        ExecutionContext ctx = new ExecutionContext();
        List<GeneratedFile> files = project != null && project.getFiles() != null ? project.getFiles() : List.of();
        contextRetriever.populateContext(ctx, message.trim(), files);

        StringBuilder prompt = new StringBuilder();
        prompt.append("You are VELQON, an autonomous senior software engineering assistant.\n");
        if (project != null) {
            prompt.append("Project: ").append(project.getName()).append(" — ").append(project.getRequirement()).append("\n");
        }
        if (!ctx.getDependencies().isEmpty()) {
            prompt.append("Dependencies: ").append(String.join(", ", ctx.getDependencies())).append("\n");
        }
        if (attachedFiles != null && !attachedFiles.isEmpty()) {
            prompt.append("Attached files:\n");
            for (GeneratedFile f : attachedFiles) {
                prompt.append("### ").append(f.getPath()).append("\n").append(f.getContent()).append("\n\n");
            }
        }
        List<ConversationDocument.ConversationMessage> history = doc.getMessages();
        if (!history.isEmpty()) {
            int start = Math.max(0, history.size() - 6);
            prompt.append("Previous messages:\n");
            for (int i = start; i < history.size(); i++) {
                ConversationDocument.ConversationMessage m = history.get(i);
                prompt.append(m.role()).append(": ").append(m.content()).append("\n");
            }
        }
        prompt.append("User request: ").append(message.trim());

        ModelSelector.SelectionDecision decision = modelSelector.selectFor(AgentRole.ARCHITECT, "CONVERSATION", prompt.length());
        LlmClient.LlmResponse response = agentRouter.runAs(AgentRole.ARCHITECT, prompt.toString());

        String execId = UUID.randomUUID().toString();
        List<String> attachedNames = attachedFiles == null ? List.of()
                : attachedFiles.stream().map(GeneratedFile::getPath).toList();
        doc.getMessages().add(new ConversationDocument.ConversationMessage(
                "user", message.trim(), null, null, execId, List.of(), attachedNames, 0, 0, 0, Instant.now()));
        doc.getMessages().add(new ConversationDocument.ConversationMessage(
                "assistant", response.text(), decision.provider(), decision.model(), execId,
                List.of("context_retrieval"), List.of(),
                response.inputTokens(), response.outputTokens(), response.latencyMs(), Instant.now()));
        doc.setUpdatedAt(Instant.now());
        return conversationRepository.save(doc);
    }

    private boolean matchesQuery(ConversationDocument doc, String qLower) {
        if (qLower == null) return true;
        if (doc.getTitle() != null && doc.getTitle().toLowerCase(Locale.ROOT).contains(qLower)) {
            return true;
        }
        return doc.getMessages().stream()
                .anyMatch(m -> m.content() != null && m.content().toLowerCase(Locale.ROOT).contains(qLower));
    }

    private String requireAuthenticatedUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null || auth.getName().isBlank()) {
            throw new IllegalArgumentException("Authentication required.");
        }
        return auth.getName();
    }

    public record ConversationPage(
            List<ConversationDocument> items,
            int total,
            int page,
            int size
    ) {}
}
