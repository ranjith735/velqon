package com.velqon.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.config.VelqonProperties;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class GeminiLlmClientTest {

    private VelqonProperties defaultProps() {
        VelqonProperties props = new VelqonProperties();
        props.getGemini().setApiKey("AIzaTestSecretKey12345");
        props.getGemini().setModel("gemini-3.5-flash-lite");
        props.getGemini().setMaxRetries(3);
        props.getGemini().setInitialBackoffMs(100);
        props.getGemini().setMaxBackoffMs(5000);
        return props;
    }

    private String okBody() {
        return """
                {
                  "candidates": [
                    {
                      "finishReason": "STOP",
                      "content": { "parts": [ { "text": "{\\"summary\\":\\"ok\\",\\"plan\\":[\\"step1\\"]}" } ] }
                    }
                  ],
                  "usageMetadata": { "promptTokenCount": 42, "candidatesTokenCount": 18 }
                }
                """;
    }

    @Test
    void parseResponse_extractsTextAndUsageMetadata() throws Exception {
        GeminiLlmClient client = new GeminiLlmClient(defaultProps(), new ObjectMapper());
        LlmClient.LlmResponse response = client.parseResponse(okBody(), 120);
        assertEquals("{\"summary\":\"ok\",\"plan\":[\"step1\"]}", response.text());
        assertEquals(42, response.inputTokens());
        assertEquals(18, response.outputTokens());
    }

    @Test
    void parseResponse_detectsMaxTokensTruncation() {
        GeminiLlmClient client = new GeminiLlmClient(defaultProps(), new ObjectMapper());
        String truncatedBody = """
                {
                  "candidates": [
                    {
                      "finishReason": "MAX_TOKENS",
                      "content": { "parts": [ { "text": "{\\"summary\\":\\"cut" } ] }
                    }
                  ]
                }
                """;
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client.parseResponse(truncatedBody, 50));
        assertTrue(ex.getMessage().contains("MAX_TOKENS"));
    }

    @Test
    void completeDetailed_retries503AndSucceeds() {
        AtomicInteger calls = new AtomicInteger(0);
        List<Long> sleeps = new ArrayList<>();
        GeminiLlmClient client = new GeminiLlmClient(
                defaultProps(),
                new ObjectMapper(),
                req -> {
                    int n = calls.incrementAndGet();
                    if (n < 3) {
                        return new GeminiLlmClient.RawResponse(503, "{\"error\":\"UNAVAILABLE\"}", null);
                    }
                    return new GeminiLlmClient.RawResponse(200, okBody(), null);
                },
                sleeps::add
        );

        LlmClient.LlmResponse res = client.completeDetailed("hello");
        assertEquals(3, calls.get());
        assertEquals(2, sleeps.size());
        assertTrue(res.text().contains("\"summary\""));
    }

    @Test
    void completeDetailed_retries429AndHonorsRetryAfter() {
        AtomicInteger calls = new AtomicInteger(0);
        List<Long> sleeps = new ArrayList<>();
        GeminiLlmClient client = new GeminiLlmClient(
                defaultProps(),
                new ObjectMapper(),
                req -> {
                    if (calls.incrementAndGet() == 1) {
                        return new GeminiLlmClient.RawResponse(429, "{\"error\":\"RATE_LIMIT\"}", "3");
                    }
                    return new GeminiLlmClient.RawResponse(200, okBody(), null);
                },
                sleeps::add
        );

        client.completeDetailed("hello");
        assertEquals(2, calls.get());
        assertEquals(List.of(3000L), sleeps);
    }

    @Test
    void completeDetailed_stopsAfterMaxRetriesOn503() {
        AtomicInteger calls = new AtomicInteger(0);
        GeminiLlmClient client = new GeminiLlmClient(
                defaultProps(),
                new ObjectMapper(),
                req -> {
                    calls.incrementAndGet();
                    return new GeminiLlmClient.RawResponse(503, "busy", null);
                },
                ms -> {}
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> client.completeDetailed("hello"));
        assertEquals(4, calls.get()); // 1 initial + 3 retries
        assertTrue(ex.getMessage().contains("503"));
    }

    @Test
    void completeDetailed_doesNotRetryAuthErrorsAndRedactsSecret() {
        AtomicInteger calls = new AtomicInteger(0);
        GeminiLlmClient client = new GeminiLlmClient(
                defaultProps(),
                new ObjectMapper(),
                req -> {
                    calls.incrementAndGet();
                    return new GeminiLlmClient.RawResponse(401, "Invalid key AIzaTestSecretKey12345", null);
                },
                ms -> {}
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> client.completeDetailed("hello"));
        assertEquals(1, calls.get());
        assertFalse(ex.getMessage().contains("AIzaTestSecretKey12345"));
        assertTrue(ex.getMessage().contains("[REDACTED]"));
    }

    @Test
    void completeDetailed_requiresApiKeyWhenDemoModeDisabled() {
        VelqonProperties props = defaultProps();
        props.getAnthropic().setDemoMode(false);
        props.getGemini().setApiKey("");

        GeminiLlmClient client = new GeminiLlmClient(props, new ObjectMapper());
        assertThrows(IllegalStateException.class, () -> client.completeDetailed("hello"));
    }

    @Test
    void completeDetailed_retriesEmptyPartsAndSucceeds() {
        AtomicInteger calls = new AtomicInteger(0);
        String emptyPartsBody = """
                {
                  "candidates": [
                    {
                      "finishReason": "STOP",
                      "content": { "parts": [] }
                    }
                  ]
                }
                """;
        GeminiLlmClient client = new GeminiLlmClient(
                defaultProps(),
                new ObjectMapper(),
                req -> {
                    if (calls.incrementAndGet() == 1) {
                        return new GeminiLlmClient.RawResponse(200, emptyPartsBody, null);
                    }
                    return new GeminiLlmClient.RawResponse(200, okBody(), null);
                },
                ms -> {}
        );

        LlmClient.LlmResponse res = client.completeDetailed("hello");
        assertEquals(2, calls.get());
        assertTrue(res.text().contains("\"summary\""));
    }

    @Test
    void parseResponse_includesFinishReasonOnEmptyParts() {
        GeminiLlmClient client = new GeminiLlmClient(defaultProps(), new ObjectMapper());
        String emptyPartsBody = """
                {
                  "candidates": [
                    {
                      "finishReason": "SAFETY",
                      "safetyRatings": [ { "category": "HARM_CATEGORY_DANGEROUS_CONTENT" } ],
                      "content": { "parts": [] }
                    }
                  ],
                  "usageMetadata": { "promptTokenCount": 120, "candidatesTokenCount": 0 }
                }
                """;
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> client.parseResponse(emptyPartsBody, 50));
        assertTrue(ex.getMessage().contains("SAFETY"));
        assertTrue(ex.getMessage().contains("promptTokens=120"));
    }

    @Test
    void completeDetailed_doesNotBlindlyRetryRecitationAndIncludesDiagnostics() {
        AtomicInteger calls = new AtomicInteger(0);
        String recitationBody = """
                {
                  "candidates": [
                    {
                      "finishReason": "RECITATION",
                      "citationMetadata": { "citationSources": [ { "uri": "https://example.com" } ] },
                      "content": { "parts": [] }
                    }
                  ],
                  "usageMetadata": { "promptTokenCount": 410, "candidatesTokenCount": 0 }
                }
                """;
        GeminiLlmClient client = new GeminiLlmClient(
                defaultProps(),
                new ObjectMapper(),
                req -> {
                    calls.incrementAndGet();
                    return new GeminiLlmClient.RawResponse(200, recitationBody, null);
                },
                ms -> {}
        );

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> client.completeDetailed("hello"));
        assertEquals(1, calls.get());
        assertTrue(ex.getMessage().contains("RECITATION"));
        assertTrue(ex.getMessage().contains("citations=1"));
        assertTrue(ex.getMessage().contains("promptTokens=410"));
    }
}
