package com.velqon.agent;

import com.velqon.llm.LlmClient;
import com.velqon.llm.ModelSelector;
import org.springframework.stereotype.Component;

@Component
public class AgentRouter {

    private final LlmClient llmClient;

    public AgentRouter(LlmClient llmClient) {
        this.llmClient = llmClient;
    }

    public LlmClient.LlmResponse runAs(AgentRole role, String taskPrompt) {
        String combinedPrompt = role.getSystemInstruction() + "\n\n" + taskPrompt;
        return llmClient.completeDetailed(combinedPrompt);
    }

    public LlmClient.LlmResponse runAs(AgentRole role, String taskPrompt, ModelSelector.SelectionDecision decision) {
        String combinedPrompt = role.getSystemInstruction() + "\n\n" + taskPrompt;
        if (decision == null) {
            return llmClient.completeDetailed(combinedPrompt);
        }
        return llmClient.completeDetailed(
                combinedPrompt,
                decision.provider(),
                decision.model(),
                decision.maxOutputTokens()
        );
    }
}
