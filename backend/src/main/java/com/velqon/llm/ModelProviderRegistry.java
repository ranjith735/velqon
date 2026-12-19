package com.velqon.llm;

import com.velqon.config.VelqonProperties;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ModelProviderRegistry {

    private final VelqonProperties properties;

    public ModelProviderRegistry(VelqonProperties properties) {
        this.properties = properties;
    }

    public List<ProviderInfo> listProviders() {
        String activeProvider = properties.getLlm().getProvider();
        return List.of(
                new ProviderInfo(
                        "gemini",
                        "Google Gemini",
                        List.of(properties.getGemini().getModel()),
                        isConfigured(properties.getGemini().getApiKey()),
                        "gemini".equalsIgnoreCase(activeProvider),
                        "Integrated via GeminiLlmClient (429/503 retry + backoff)"
                ),
                new ProviderInfo(
                        "anthropic",
                        "Anthropic Claude",
                        List.of(properties.getAnthropic().getModel(), "claude-3-5-sonnet-20241022"),
                        isConfigured(properties.getAnthropic().getApiKey()),
                        "anthropic".equalsIgnoreCase(activeProvider),
                        "Integrated via AnthropicLlmClient"
                ),
                new ProviderInfo(
                        "openai",
                        "OpenAI",
                        List.of(properties.getProviders().getOpenaiModel()),
                        isConfigured(properties.getProviders().getOpenaiApiKey()),
                        false,
                        isConfigured(properties.getProviders().getOpenaiApiKey())
                                ? "API key detected; adapter requires activation"
                                : "Set OPENAI_API_KEY on server to configure"
                ),
                new ProviderInfo(
                        "deepseek",
                        "DeepSeek",
                        List.of(properties.getProviders().getDeepseekModel()),
                        isConfigured(properties.getProviders().getDeepseekApiKey()),
                        false,
                        isConfigured(properties.getProviders().getDeepseekApiKey())
                                ? "API key detected; adapter requires activation"
                                : "Set DEEPSEEK_API_KEY on server to configure"
                ),
                new ProviderInfo(
                        "mistral",
                        "Mistral AI",
                        List.of("mistral-large-2411"),
                        isConfigured(properties.getProviders().getMistralApiKey()),
                        false,
                        isConfigured(properties.getProviders().getMistralApiKey())
                                ? "API key detected; adapter requires activation"
                                : "Set MISTRAL_API_KEY on server to configure"
                ),
                new ProviderInfo(
                        "xai",
                        "xAI Grok",
                        List.of("grok-2-1212"),
                        isConfigured(properties.getProviders().getXaiApiKey()),
                        false,
                        isConfigured(properties.getProviders().getXaiApiKey())
                                ? "API key detected; adapter requires activation"
                                : "Set XAI_API_KEY on server to configure"
                ),
                new ProviderInfo(
                        "openrouter",
                        "Open-Source / OpenRouter",
                        List.of(properties.getProviders().getOpenrouterModel()),
                        isConfigured(properties.getProviders().getOpenrouterApiKey()),
                        false,
                        isConfigured(properties.getProviders().getOpenrouterApiKey())
                                ? "API key detected; adapter requires activation"
                                : "Set OPENROUTER_API_KEY on server to configure"
                )
        );
    }

    private boolean isConfigured(String key) {
        return key != null && !key.isBlank() && !key.startsWith("your-") && !key.startsWith("change-this");
    }

    public record ProviderInfo(
            String id,
            String name,
            List<String> models,
            boolean configured,
            boolean active,
            String notes
    ) {}
}
