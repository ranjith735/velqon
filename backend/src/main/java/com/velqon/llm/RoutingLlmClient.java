package com.velqon.llm;

import com.velqon.config.VelqonProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Primary {@link LlmClient} that routes to the configured active provider and falls back
 * to another configured provider only when the primary returns an empty/blocked response.
 */
@Primary
@Component
public class RoutingLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(RoutingLlmClient.class);

    private final VelqonProperties properties;
    private final GeminiLlmClient geminiLlmClient;
    private final AnthropicLlmClient anthropicLlmClient;
    private volatile String anthropicUnavailableReason;

    public RoutingLlmClient(
            VelqonProperties properties,
            GeminiLlmClient geminiLlmClient,
            AnthropicLlmClient anthropicLlmClient
    ) {
        this.properties = properties;
        this.geminiLlmClient = geminiLlmClient;
        this.anthropicLlmClient = anthropicLlmClient;
    }

    @Override
    public String complete(String prompt) {
        return completeDetailed(prompt).text();
    }

    @Override
    public LlmResponse completeDetailed(String prompt) {
        return completeDetailed(prompt, null, null, null);
    }

    @Override
    public LlmResponse completeDetailed(
            String prompt,
            String providerOverride,
            String modelOverride,
            Integer maxTokensOverride
    ) {
        String active = (providerOverride != null && !providerOverride.isBlank())
                ? providerOverride.trim()
                : properties.getLlm().getProvider();
        boolean useGemini = "gemini".equalsIgnoreCase(active);
        if (!useGemini) {
            return anthropicLlmClient.completeDetailed(prompt, active, modelOverride, maxTokensOverride);
        }

        try {
            return geminiLlmClient.completeDetailed(prompt, active, modelOverride, maxTokensOverride);
        } catch (IllegalStateException primaryEx) {
            boolean explicitOverride = providerOverride != null && !providerOverride.isBlank();
            if (!explicitOverride && shouldFallbackToAnthropic(primaryEx)) {
                log.warn("Primary provider gemini failed ({}); falling back to configured anthropic provider.",
                        primaryEx.getMessage());
                try {
                    return anthropicLlmClient.completeDetailed(prompt, "anthropic", null, maxTokensOverride);
                } catch (RuntimeException fallbackEx) {
                    String fbMsg = fallbackEx.getMessage() == null ? "" : fallbackEx.getMessage();
                    if (fbMsg.contains("credit balance is too low") || fbMsg.contains("(401)") || fbMsg.contains("(403)")) {
                        anthropicUnavailableReason = fbMsg.contains("credit balance is too low")
                                ? "Anthropic credit balance is too low"
                                : "Anthropic API authentication/permission failure";
                    }
                    throw new IllegalStateException(
                            "Primary provider gemini failed (" + primaryEx.getMessage()
                                    + "); fallback provider anthropic also failed (" + fbMsg + ").",
                            fallbackEx
                    );
                }
            }
            throw primaryEx;
        }
    }

    private boolean shouldFallbackToAnthropic(IllegalStateException ex) {
        String msg = ex.getMessage() == null ? "" : ex.getMessage();
        boolean recoverableFailure = msg.contains("empty parts")
                || msg.contains("no candidates")
                || msg.contains("RECITATION")
                || msg.contains("MAX_TOKENS")
                || msg.contains("503")
                || msg.contains("429");
        return recoverableFailure
                && anthropicUnavailableReason == null
                && hasConfiguredKey(properties.getAnthropic().getApiKey());
    }

    public String getAnthropicUnavailableReason() {
        return anthropicUnavailableReason;
    }

    private boolean hasConfiguredKey(String key) {
        return key != null
                && !key.isBlank()
                && !key.startsWith("your-")
                && !key.startsWith("change-this");
    }
}
