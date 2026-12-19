package com.velqon.llm;

import com.velqon.agent.AgentRole;
import com.velqon.config.VelqonProperties;
import com.velqon.model.ExecutionContext;
import org.springframework.stereotype.Component;

@Component
public class ModelSelector {

    private final VelqonProperties properties;

    public ModelSelector(VelqonProperties properties) {
        this.properties = properties;
    }

    public SelectionDecision selectFor(AgentRole role, String stage, int contextChars) {
        return selectFor(role, stage, contextChars, null, null);
    }

    /**
     * Resolves provider, model, and per-stage output token limit with explicit precedence:
     * project/user override > role/stage policy > server default.
     */
    public SelectionDecision selectFor(
            AgentRole role,
            String stage,
            int contextChars,
            String projectProviderOverride,
            String projectModelOverride
    ) {
        String serverProvider = properties.getLlm().getProvider();
        String provider = (projectProviderOverride != null && !projectProviderOverride.isBlank())
                ? projectProviderOverride.trim().toLowerCase(java.util.Locale.ROOT)
                : serverProvider;
        boolean isGemini = "gemini".equalsIgnoreCase(provider);
        String defaultModel = isGemini
                ? properties.getGemini().getModel()
                : properties.getAnthropic().getModel();

        String model;
        String precedence;
        if (projectModelOverride != null && !projectModelOverride.isBlank()) {
            model = projectModelOverride.trim();
            precedence = "project-override";
        } else {
            model = defaultModel;
            precedence = "server-default";
        }
        int maxOutputTokens = maxOutputTokensForStage(stage, isGemini);
        boolean demo = properties.getAnthropic().isDemoMode();

        String modeTag = demo ? " [DEMO_MODE]" : "";
        String reason = "Selected " + provider + " (" + model + ", maxTokens=" + maxOutputTokens
                + ", " + precedence + ")" + modeTag
                + " for " + role.name() + "/" + stage + " (context=" + contextChars + " chars)";
        return new SelectionDecision(provider, model, maxOutputTokens, reason);
    }

    int maxOutputTokensForStage(String stage, boolean isGemini) {
        int cap = isGemini ? properties.getGemini().getMaxTokens() : properties.getAnthropic().getMaxTokens();
        if (stage == null) {
            return cap;
        }
        String upper = stage.toUpperCase(java.util.Locale.ROOT);
        int desired = cap;
        if (upper.startsWith("ANALYZE") || upper.startsWith("CHAT")) {
            desired = 2048;
        } else if (upper.startsWith("DOCS") || upper.startsWith("REVIEW")) {
            desired = 4096;
        } else if (upper.startsWith("GENERATE") || upper.startsWith("DEBUG")) {
            desired = 8192;
        }
        return Math.min(cap, desired);
    }

    public void recordDecision(
            ExecutionContext ctx,
            String stage,
            AgentRole role,
            SelectionDecision decision,
            LlmClient.LlmResponse response
    ) {
        if (ctx == null || decision == null || response == null) {
            return;
        }
        ctx.getModelDecisions().add(new ExecutionContext.ModelSelectionRecord(
                stage,
                role.name(),
                decision.provider(),
                decision.model(),
                decision.reason(),
                response.inputTokens(),
                response.outputTokens(),
                response.latencyMs(),
                null
        ));
    }

    public record SelectionDecision(String provider, String model, int maxOutputTokens, String reason) {
        public SelectionDecision(String provider, String model, String reason) {
            this(provider, model, 8192, reason);
        }
    }
}
