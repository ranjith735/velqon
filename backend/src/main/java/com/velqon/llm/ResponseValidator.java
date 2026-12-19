package com.velqon.llm;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.io.JsonEOFException;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.model.GeneratedFile;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

@Component
public class ResponseValidator {

    private final ObjectMapper objectMapper;

    public ResponseValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper.copy()
                .enable(JsonParser.Feature.ALLOW_UNQUOTED_FIELD_NAMES)
                .enable(JsonReadFeature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER.mappedFeature());
    }

    public String stripCodeFences(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("LLM response is null");
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    public String extractJsonObject(String cleaned) {
        if (cleaned.startsWith("[")) {
            throw new IllegalArgumentException("Expected JSON object from LLM, got JSON array");
        }
        if (cleaned.startsWith("{") && cleaned.endsWith("}")) {
            return cleaned;
        }
        int firstBrace = cleaned.indexOf('{');
        if (firstBrace < 0) {
            throw new IllegalArgumentException("No JSON object found in LLM response");
        }
        int lastBrace = cleaned.lastIndexOf('}');
        if (lastBrace < firstBrace) {
            throw new IllegalArgumentException("Truncated JSON from LLM: missing closing brace");
        }
        return cleaned.substring(firstBrace, lastBrace + 1).trim();
    }

    public JsonNode validateAnalysis(String rawResponse) {
        JsonNode node = parseJson(rawResponse);
        requireText(node, "summary");
        if (!node.has("plan") || !node.get("plan").isArray()) {
            throw new IllegalArgumentException("Analysis JSON missing 'plan' array");
        }
        return node;
    }

    public GeneratedBundle validateGeneratedFiles(String rawResponse) {
        JsonNode node = parseJson(rawResponse);
        String testCommand = node.path("testCommand").asText("mvn test").trim();
        if (testCommand.isEmpty()) {
            testCommand = "mvn test";
        }
        JsonNode filesNode = node.get("files");
        if (filesNode == null || !filesNode.isArray() || filesNode.isEmpty()) {
            throw new IllegalArgumentException("Generated JSON missing non-empty 'files' array");
        }

        List<GeneratedFile> files = new ArrayList<>();
        for (JsonNode fileNode : filesNode) {
            String path = requireText(fileNode, "path");
            if (!fileNode.has("content") || !fileNode.get("content").isTextual()) {
                throw new IllegalArgumentException("File entry missing textual 'content' for path: " + path);
            }
            validateSafeRelativePath(path);
            String content = fileNode.get("content").asText();
            if (path.equals("pom.xml") || path.endsWith("/pom.xml")) {
                validatePomDependencies(content);
            }
            files.add(new GeneratedFile(path, content));
        }
        return new GeneratedBundle(testCommand, files);
    }

    private void validatePomDependencies(String pomContent) {
        if (pomContent != null && pomContent.contains("<artifactId>junit.jupiter</artifactId>")) {
            throw new IllegalArgumentException(
                    "Malformed Maven dependency in pom.xml: use 'junit-jupiter' instead of 'junit.jupiter'."
            );
        }
    }

    public String validateDocs(String rawResponse) {
        JsonNode node = parseJson(rawResponse);
        return requireText(node, "markdown");
    }

    public void validateSafeRelativePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank() || rawPath.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid file path: " + rawPath);
        }
        if (rawPath.startsWith("/") || rawPath.startsWith("\\") || rawPath.contains(":")) {
            throw new IllegalArgumentException("Absolute or drive-prefixed path is not allowed: " + rawPath);
        }
        Path normalized = Paths.get(rawPath).normalize();
        if (normalized.isAbsolute() || normalized.startsWith("..")) {
            throw new IllegalArgumentException("Path traversal is not allowed: " + rawPath);
        }
    }

    private JsonNode parseJson(String rawResponse) {
        String cleaned = stripCodeFences(rawResponse);
        String candidate = extractJsonObject(cleaned);
        try {
            JsonNode node = objectMapper.readTree(candidate);
            if (!node.isObject()) {
                throw new IllegalArgumentException("Expected JSON object from LLM, got " + node.getNodeType());
            }
            return node;
        } catch (JsonEOFException e) {
            throw new IllegalArgumentException("Truncated JSON from LLM: " + e.getOriginalMessage(), e);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid JSON from LLM: " + e.getMessage(), e);
        }
    }

    private String requireText(JsonNode node, String field) {
        if (!node.has(field) || !node.get(field).isTextual() || node.get(field).asText().isBlank()) {
            throw new IllegalArgumentException("Missing or blank required field: " + field);
        }
        return node.get(field).asText();
    }

    public record GeneratedBundle(String testCommand, List<GeneratedFile> files) {}
}
