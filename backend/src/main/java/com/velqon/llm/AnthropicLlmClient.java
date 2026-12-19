package com.velqon.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.config.VelqonProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
public class AnthropicLlmClient implements LlmClient {

    private final VelqonProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public AnthropicLlmClient(VelqonProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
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
        String apiKey = properties.getAnthropic().getApiKey();
        if (apiKey == null || apiKey.isBlank() || apiKey.startsWith("your-")) {
            if (properties.getAnthropic().isDemoMode()) {
                return demoResponse(prompt);
            }
            throw new IllegalStateException("ANTHROPIC_API_KEY is not configured. Set it in .env or environment variables.");
        }

        String model = (modelOverride != null && !modelOverride.isBlank())
                ? modelOverride.trim()
                : properties.getAnthropic().getModel();
        int maxTokens = (maxTokensOverride != null && maxTokensOverride > 0)
                ? maxTokensOverride
                : properties.getAnthropic().getMaxTokens();

        long startMs = System.currentTimeMillis();
        try {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "max_tokens", maxTokens,
                    "messages", List.of(Map.of("role", "user", "content", prompt))
            );

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getAnthropic().getApiUrl()))
                    .timeout(Duration.ofSeconds(properties.getAnthropic().getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Anthropic API error (" + response.statusCode() + "): " + response.body());
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode content = root.path("content");
            if (!content.isArray() || content.isEmpty()) {
                throw new IllegalStateException("Anthropic API returned empty content.");
            }
            String text = content.get(0).path("text").asText();
            int inputTokens = root.path("usage").path("input_tokens").asInt(0);
            int outputTokens = root.path("usage").path("output_tokens").asInt(0);
            long latencyMs = System.currentTimeMillis() - startMs;
            return new LlmResponse(text, inputTokens, outputTokens, latencyMs);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to call Anthropic API: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling Anthropic API", e);
        }
    }

    static LlmResponse demoResponse(String prompt) {
        if (prompt.contains("\"markdown\"")) {
            return new LlmResponse("""
                    {
                      "markdown": "# Demo Cart Service\\n\\nGenerated and verified via VELQON demo mode.\\n\\n## Run Tests\\n```bash\\nmvn test\\n```"
                    }
                    """, 90, 60, 15);
        }
        if (prompt.contains("\"issues\"")) {
            return new LlmResponse("""
                    {
                      "approved": true,
                      "summary": "Demo review passed: clean structure and unit test coverage.",
                      "issues": []
                    }
                    """, 80, 45, 15);
        }
        if (prompt.contains("\"files\"")) {
            return new LlmResponse("""
                    {
                      "testCommand": "mvn test",
                      "files": [
                        {
                          "path": "pom.xml",
                          "content": "<project xmlns=\\"http://maven.apache.org/POM/4.0.0\\"><modelVersion>4.0.0</modelVersion><groupId>com.example</groupId><artifactId>demo-cart</artifactId><version>1.0.0</version><properties><maven.compiler.source>21</maven.compiler.source><maven.compiler.target>21</maven.compiler.target></properties><dependencies><dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>5.11.4</version><scope>test</scope></dependency></dependencies><build><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-surefire-plugin</artifactId><version>3.5.2</version></plugin></plugins></build></project>"
                        },
                        {
                          "path": "src/main/java/com/example/CartService.java",
                          "content": "package com.example;\\nimport java.util.*;\\npublic class CartService {\\n  private final Map<String, Double> items = new LinkedHashMap<>();\\n  private double discountPercent = 0.0;\\n  public void addItem(String id, double price, int qty) {\\n    if (price < 0 || qty <= 0) throw new IllegalArgumentException(\\"Invalid item\\");\\n    items.merge(id, price * qty, Double::sum);\\n  }\\n  public void applyDiscountPercent(double pct) {\\n    if (pct < 0 || pct > 100) throw new IllegalArgumentException(\\"Invalid discount\\");\\n    this.discountPercent = pct;\\n  }\\n  public double getTotal() {\\n    double sum = items.values().stream().mapToDouble(Double::doubleValue).sum();\\n    return sum * (1.0 - discountPercent / 100.0);\\n  }\\n}"
                        },
                        {
                          "path": "src/test/java/com/example/CartServiceTest.java",
                          "content": "package com.example;\\nimport org.junit.jupiter.api.Test;\\nimport static org.junit.jupiter.api.Assertions.*;\\nclass CartServiceTest {\\n  @Test void calculatesDiscountedTotal() {\\n    CartService cart = new CartService();\\n    cart.addItem(\\"book\\", 50.0, 2);\\n    cart.applyDiscountPercent(10.0);\\n    assertEquals(90.0, cart.getTotal(), 0.001);\\n  }\\n}"
                        }
                      ]
                    }
                    """, 250, 320, 40);
        }
        return new LlmResponse("""
                {
                  "summary": "Java 21 Maven service generated in demo mode.",
                  "entities": ["Item", "CartService"],
                  "endpoints": ["addItem", "removeItem", "updateQuantity", "applyDiscountPercent", "getTotal"],
                  "techStack": "Java 21 + Maven + JUnit 5",
                  "plan": ["Create pom.xml", "Implement Item and CartService", "Add JUnit 5 unit tests"]
                }
                """, 120, 95, 25);
    }
}
