package com.velqon.llm;

public interface LlmClient {

    String complete(String prompt);

    default LlmResponse completeDetailed(String prompt) {
        long start = System.currentTimeMillis();
        String text = complete(prompt);
        long latencyMs = System.currentTimeMillis() - start;
        return new LlmResponse(text, 0, 0, latencyMs);
    }

    default LlmResponse completeDetailed(
            String prompt,
            String providerOverride,
            String modelOverride,
            Integer maxTokensOverride
    ) {
        return completeDetailed(prompt);
    }

    record LlmResponse(String text, int inputTokens, int outputTokens, long latencyMs) {}
}
