package com.velqon.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.config.VelqonProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class GeminiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiLlmClient.class);

    private final VelqonProperties properties;
    private final ObjectMapper objectMapper;
    private final Transport transport;
    private final Sleeper sleeper;

    @Autowired
    public GeminiLlmClient(VelqonProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, defaultTransport(), Thread::sleep);
    }

    GeminiLlmClient(VelqonProperties properties, ObjectMapper objectMapper, Transport transport, Sleeper sleeper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transport = transport;
        this.sleeper = sleeper;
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
        String apiKey = properties.getGemini().getApiKey();
        if (apiKey == null || apiKey.isBlank() || apiKey.startsWith("your-")) {
            if (properties.getAnthropic().isDemoMode()) {
                return AnthropicLlmClient.demoResponse(prompt);
            }
            throw new IllegalStateException("GEMINI_API_KEY is not configured. Set it in .env or environment variables.");
        }

        String model = (modelOverride != null && !modelOverride.isBlank())
                ? modelOverride.trim()
                : properties.getGemini().getModel();
        if (model == null || model.isBlank()) {
            throw new IllegalStateException("GEMINI_MODEL is not configured. Set it in .env or environment variables.");
        }
        int maxTokens = (maxTokensOverride != null && maxTokensOverride > 0)
                ? maxTokensOverride
                : properties.getGemini().getMaxTokens();

        String baseUrl = properties.getGemini().getApiUrl().replaceAll("/+$", "");
        String endpoint = baseUrl + "/models/" + model + ":generateContent";
        long startMs = System.currentTimeMillis();

        try {
            RawResponse response = sendWithRetry(endpoint, apiKey, prompt, maxTokens);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Gemini API error (" + response.statusCode() + "): "
                        + sanitizeMessage(response.body(), apiKey));
            }

            return parseResponse(response.body(), System.currentTimeMillis() - startMs);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to call Gemini API: " + sanitizeMessage(e.getMessage(), apiKey), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling Gemini API", e);
        }
    }

    LlmResponse parseResponse(String responseBody, long latencyMs) throws IOException {
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) {
            throw new IllegalStateException("Gemini API returned no candidates.");
        }
        JsonNode firstCandidate = candidates.get(0);
        String finishReason = firstCandidate.path("finishReason").asText("");
        if ("MAX_TOKENS".equalsIgnoreCase(finishReason)) {
            throw new IllegalStateException("Gemini response truncated (finishReason=MAX_TOKENS). Increase GEMINI_MAX_TOKENS.");
        }

        JsonNode parts = firstCandidate.path("content").path("parts");
        if (!parts.isArray() || parts.isEmpty()) {
            String reason = finishReason.isBlank() ? "UNKNOWN" : finishReason;
            String diag = summarizeCandidateDiagnostics(root, firstCandidate);
            log.warn("Gemini API returned empty parts (finishReason={}, {})", reason, diag);
            throw new IllegalStateException("Gemini API returned empty parts (finishReason=" + reason + ", " + diag + ").");
        }
        String text = parts.get(0).path("text").asText();
        int inputTokens = root.path("usageMetadata").path("promptTokenCount").asInt(0);
        int outputTokens = root.path("usageMetadata").path("candidatesTokenCount").asInt(0);
        return new LlmResponse(text, inputTokens, outputTokens, latencyMs);
    }

    private String summarizeCandidateDiagnostics(JsonNode root, JsonNode candidate) {
        int citationSources = candidate.path("citationMetadata").path("citationSources").size();
        int safetyCount = candidate.path("safetyRatings").size();
        int promptTokens = root.path("usageMetadata").path("promptTokenCount").asInt(0);
        int candidatesTokens = root.path("usageMetadata").path("candidatesTokenCount").asInt(0);
        int thoughtsTokens = root.path("usageMetadata").path("thoughtsTokenCount").asInt(0);
        return "citations=" + citationSources
                + ", safetyRatings=" + safetyCount
                + ", promptTokens=" + promptTokens
                + ", candidateTokens=" + candidatesTokens
                + ", thoughtsTokens=" + thoughtsTokens;
    }

    private HttpRequest buildRequest(String endpoint, String apiKey, String prompt, int maxTokens) throws IOException {
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                "generationConfig", Map.of(
                        "maxOutputTokens", maxTokens,
                        "responseMimeType", "application/json"
                )
        );
        String payload = objectMapper.writeValueAsString(body);

        return HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(properties.getGemini().getTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
    }

    private RawResponse sendWithRetry(String endpoint, String apiKey, String prompt, int maxTokens) throws IOException, InterruptedException {
        int maxRetries = Math.max(0, properties.getGemini().getMaxRetries());
        int totalAttempts = maxRetries + 1;
        HttpRequest request = buildRequest(endpoint, apiKey, prompt, maxTokens);

        for (int attempt = 1; attempt <= totalAttempts; attempt++) {
            try {
                RawResponse response = transport.send(request);
                int status = response.statusCode();

                if (status >= 200 && status < 300) {
                    if (isRetryableEmptyParts(response.body()) && attempt < totalAttempts) {
                        long delayMs = computeDelayMs(attempt, null);
                        log.warn("Gemini returned empty parts (attempt={}/{}), retrying in {} ms",
                                attempt, totalAttempts, delayMs);
                        sleeper.sleep(delayMs);
                        continue;
                    }
                    return response;
                }
                if (isQuotaExhausted(status, response.body())) {
                    throw new IllegalStateException("Gemini quota exhausted (" + status + "): "
                            + sanitizeMessage(response.body(), apiKey));
                }
                if (!isRetryableStatus(status) || attempt == totalAttempts) {
                    return response;
                }

                long delayMs = computeDelayMs(attempt, response.retryAfterHeader());
                log.warn("Gemini transient error (status={}, attempt={}/{}), retrying in {} ms",
                        status, attempt, totalAttempts, delayMs);
                sleeper.sleep(delayMs);
            } catch (IOException ex) {
                if (attempt == totalAttempts) {
                    throw ex;
                }
                long delayMs = computeDelayMs(attempt, null);
                log.warn("Gemini I/O error (attempt={}/{}): {}, retrying in {} ms",
                        attempt, totalAttempts, sanitizeMessage(ex.getMessage(), apiKey), delayMs);
                sleeper.sleep(delayMs);
            }
        }
        throw new IllegalStateException("Exhausted Gemini retry attempts.");
    }

    boolean isRetryableStatus(int status) {
        return status == 429 || status == 500 || status == 502 || status == 503;
    }

    boolean isRetryableEmptyParts(String body) {
        if (body == null || body.isBlank()) {
            return true;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                return true;
            }
            JsonNode first = candidates.get(0);
            String finishReason = first.path("finishReason").asText("");
            if ("MAX_TOKENS".equalsIgnoreCase(finishReason)
                    || "SAFETY".equalsIgnoreCase(finishReason)
                    || "PROHIBITED_CONTENT".equalsIgnoreCase(finishReason)
                    || "RECITATION".equalsIgnoreCase(finishReason)
                    || "SPII".equalsIgnoreCase(finishReason)
                    || "BLOCKLIST".equalsIgnoreCase(finishReason)) {
                return false;
            }
            JsonNode parts = first.path("content").path("parts");
            return !parts.isArray() || parts.isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    boolean isQuotaExhausted(int status, String body) {
        if (status != 429 || body == null) {
            return false;
        }
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("exceeded your current quota")
                || lower.contains("limit: 0")
                || lower.contains("billing");
    }

    long computeDelayMs(int attempt, String retryAfterHeader) {
        long maxBackoff = Math.max(1000L, properties.getGemini().getMaxBackoffMs());
        if (retryAfterHeader != null && !retryAfterHeader.isBlank()) {
            try {
                long seconds = Long.parseLong(retryAfterHeader.trim());
                if (seconds > 0) {
                    return Math.min(seconds * 1000L, maxBackoff);
                }
            } catch (NumberFormatException ignored) {
                // Fall back to exponential backoff when Retry-After is not an integer
            }
        }
        long initial = Math.max(100L, properties.getGemini().getInitialBackoffMs());
        long exp = initial * (1L << Math.min(attempt - 1, 10));
        double jitter = 0.75 + ThreadLocalRandom.current().nextDouble() * 0.5;
        long withJitter = Math.round(exp * jitter);
        return Math.min(withJitter, maxBackoff);
    }

    private String sanitizeMessage(String msg, String apiKey) {
        if (msg == null) {
            return "";
        }
        if (apiKey != null && !apiKey.isBlank()) {
            return msg.replace(apiKey, "[REDACTED]");
        }
        return msg;
    }

    private static Transport defaultTransport() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        return req -> {
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            String retryAfter = resp.headers().firstValue("Retry-After").orElse(null);
            return new RawResponse(resp.statusCode(), resp.body(), retryAfter);
        };
    }

    interface Transport {
        RawResponse send(HttpRequest request) throws IOException, InterruptedException;
    }

    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    record RawResponse(int statusCode, String body, String retryAfterHeader) {}
}
