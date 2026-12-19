package com.velqon.llm;

import com.velqon.agent.AgentRole;
import com.velqon.config.VelqonProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModelSelectorTest {

    @Test
    void selectFor_appliesPrecedenceAndStageTokenLimits() {
        VelqonProperties props = new VelqonProperties();
        props.getLlm().setProvider("gemini");
        props.getGemini().setModel("gemini-3.5-flash-lite");
        props.getGemini().setMaxTokens(8192);
        props.getAnthropic().setModel("claude-sonnet-4-20250514");

        ModelSelector selector = new ModelSelector(props);

        // Server default + stage token limits
        ModelSelector.SelectionDecision analyze = selector.selectFor(AgentRole.ARCHITECT, "ANALYZE", 100, null, null);
        assertEquals("gemini", analyze.provider());
        assertEquals("gemini-3.5-flash-lite", analyze.model());
        assertEquals(2048, analyze.maxOutputTokens());

        ModelSelector.SelectionDecision docs = selector.selectFor(AgentRole.ARCHITECT, "DOCS", 100, null, null);
        assertEquals(4096, docs.maxOutputTokens());

        // Project override takes precedence over server default
        ModelSelector.SelectionDecision override = selector.selectFor(
                AgentRole.CODER, "GENERATE", 500, "anthropic", "claude-3-5-sonnet-20241022");
        assertEquals("anthropic", override.provider());
        assertEquals("claude-3-5-sonnet-20241022", override.model());
        assertEquals(4096, override.maxOutputTokens());
        assertTrue(override.reason().contains("project-override"));
    }
}
