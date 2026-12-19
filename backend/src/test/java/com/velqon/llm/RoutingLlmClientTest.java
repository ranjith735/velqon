package com.velqon.llm;

import com.velqon.config.VelqonProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoutingLlmClientTest {

    @Test
    void completeDetailed_fallsBackToConfiguredAnthropicWhenGeminiReturnsRecitation() {
        VelqonProperties props = new VelqonProperties();
        props.getLlm().setProvider("gemini");
        props.getAnthropic().setApiKey("sk-ant-test-configured");

        GeminiLlmClient gemini = mock(GeminiLlmClient.class);
        AnthropicLlmClient anthropic = mock(AnthropicLlmClient.class);
        when(gemini.completeDetailed(eq("prompt"), any(), any(), any()))
                .thenThrow(new IllegalStateException("Gemini API returned empty parts (finishReason=RECITATION, citations=1)."));
        when(anthropic.completeDetailed(eq("prompt"), any(), any(), any()))
                .thenReturn(new LlmClient.LlmResponse("{\"ok\":true}", 10, 20, 150));

        RoutingLlmClient router = new RoutingLlmClient(props, gemini, anthropic);
        LlmClient.LlmResponse res = router.completeDetailed("prompt");

        assertEquals("{\"ok\":true}", res.text());
        verify(gemini, times(1)).completeDetailed(eq("prompt"), any(), any(), any());
        verify(anthropic, times(1)).completeDetailed(eq("prompt"), any(), any(), any());
    }

    @Test
    void completeDetailed_failsHonestlyWhenNoFallbackProviderConfigured() {
        VelqonProperties props = new VelqonProperties();
        props.getLlm().setProvider("gemini");
        props.getAnthropic().setApiKey("");

        GeminiLlmClient gemini = mock(GeminiLlmClient.class);
        AnthropicLlmClient anthropic = mock(AnthropicLlmClient.class);
        when(gemini.completeDetailed(eq("prompt"), any(), any(), any()))
                .thenThrow(new IllegalStateException("Gemini API returned empty parts (finishReason=RECITATION)."));

        RoutingLlmClient router = new RoutingLlmClient(props, gemini, anthropic);
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> router.completeDetailed("prompt"));

        assertTrue(ex.getMessage().contains("RECITATION"));
        verifyNoInteractions(anthropic);
    }
}
