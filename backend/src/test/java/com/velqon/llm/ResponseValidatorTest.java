package com.velqon.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ResponseValidatorTest {

    private ResponseValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ResponseValidator(new ObjectMapper());
    }

    @Test
    void validateAnalysis_stripsMarkdownFencesAndParsesPlan() {
        String raw = """
                ```json
                {
                  "summary": "Shopping cart service",
                  "entities": ["Item", "Cart"],
                  "plan": ["Create Item", "Create CartService"]
                }
                ```
                """;

        JsonNode node = validator.validateAnalysis(raw);
        assertEquals("Shopping cart service", node.get("summary").asText());
        assertEquals(2, node.get("plan").size());
    }

    @Test
    void validateAnalysis_rejectsMissingPlan() {
        String raw = """
                { "summary": "Missing plan" }
                """;
        assertThrows(IllegalArgumentException.class, () -> validator.validateAnalysis(raw));
    }

    @Test
    void validateGeneratedFiles_parsesValidBundle() {
        String raw = """
                {
                  "testCommand": "mvn test",
                  "files": [
                    { "path": "pom.xml", "content": "<project/>" },
                    { "path": "src/main/java/App.java", "content": "class App {}" }
                  ]
                }
                """;

        ResponseValidator.GeneratedBundle bundle = validator.validateGeneratedFiles(raw);
        assertEquals("mvn test", bundle.testCommand());
        assertEquals(2, bundle.files().size());
        assertEquals("pom.xml", bundle.files().get(0).getPath());
    }

    @Test
    void validateGeneratedFiles_rejectsPathTraversal() {
        String raw = """
                {
                  "testCommand": "mvn test",
                  "files": [
                    { "path": "../../etc/passwd", "content": "bad" }
                  ]
                }
                """;
        assertThrows(IllegalArgumentException.class, () -> validator.validateGeneratedFiles(raw));
    }

    @Test
    void validateSafeRelativePath_rejectsAbsoluteAndDrivePaths() {
        assertThrows(IllegalArgumentException.class, () -> validator.validateSafeRelativePath("/etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateSafeRelativePath("C:\\Windows\\win.ini"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateSafeRelativePath("src/../../secret.txt"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateSafeRelativePath(" "));
        assertDoesNotThrow(() -> validator.validateSafeRelativePath("src/main/java/com/example/Cart.java"));
    }

    @Test
    void validateDocs_requiresMarkdownField() {
        assertEquals("# Docs", validator.validateDocs("{\"markdown\": \"# Docs\"}"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateDocs("{\"markdown\": \"\"}"));
    }

    @Test
    void validateAnalysis_handlesUnquotedFieldNamesFromLlm() {
        String raw = """
                {
                  "summary": "Hello world",
                  is_endpoint: false,
                  "plan": ["Create HelloWorld"]
                }
                """;
        JsonNode node = validator.validateAnalysis(raw);
        assertEquals("Hello world", node.get("summary").asText());
        assertEquals(1, node.get("plan").size());
    }

    @Test
    void validateAnalysis_detectsTruncatedJson() {
        String truncated = "{\"summary\": \"cut off mid-string";
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> validator.validateAnalysis(truncated));
        assertTrue(ex.getMessage().contains("Truncated JSON"));
    }

    @Test
    void validateAnalysis_rejectsUnexpectedJsonArray() {
        String array = "[{\"summary\": \"wrong root type\"}]";
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> validator.validateAnalysis(array));
        assertTrue(ex.getMessage().contains("JSON array"));
    }

    @Test
    void validateAnalysis_extractsJsonObjectFromSurroundingProse() {
        String wrapped = "Here is the plan:\n{\"summary\":\"Cart\",\"plan\":[\"step1\"]}\nDone.";
        JsonNode node = validator.validateAnalysis(wrapped);
        assertEquals("Cart", node.get("summary").asText());
    }

    @Test
    void validateGeneratedFiles_handlesEscapedSingleQuoteInJavaString() {
        String raw = "{\"testCommand\":\"mvn test\",\"files\":[{\"path\":\"Item.java\",\"content\":\"char q = '\\\\\\'';\"}]}";
        ResponseValidator.GeneratedBundle bundle = validator.validateGeneratedFiles(raw);
        assertEquals(1, bundle.files().size());
    }

    @Test
    void validateGeneratedFiles_rejectsMalformedJunitJupiterDotCoordinate() {
        String raw = "{\"testCommand\":\"mvn test\",\"files\":[{\"path\":\"pom.xml\",\"content\":\"<project><dependencies><dependency><groupId>org.junit.jupiter</groupId><artifactId>junit.jupiter</artifactId><version>5.11.4</version></dependency></dependencies></project>\"}]}";
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> validator.validateGeneratedFiles(raw));
        assertTrue(ex.getMessage().contains("junit-jupiter"));
    }

    @Test
    void validateGeneratedFiles_acceptsValidJunitJupiterHyphenCoordinate() {
        String raw = "{\"testCommand\":\"mvn test\",\"files\":[{\"path\":\"pom.xml\",\"content\":\"<project><dependencies><dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>5.11.4</version></dependency></dependencies></project>\"}]}";
        ResponseValidator.GeneratedBundle bundle = validator.validateGeneratedFiles(raw);
        assertEquals(1, bundle.files().size());
    }
}
