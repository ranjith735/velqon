package com.velqon.llm;

import com.velqon.model.GeneratedFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptsTest {

    private final Prompts prompts = new Prompts();

    @Test
    void analyzePrompt_includesRequirementAndJsonSchema() {
        String prompt = prompts.analyzePrompt("Build a shopping cart");
        assertTrue(prompt.contains("Build a shopping cart"));
        assertTrue(prompt.contains("\"plan\""));
        assertTrue(prompt.contains("valid JSON"));
        assertTrue(prompt.contains("double-quoted"));
    }

    @Test
    void generatePrompt_includesRequirementAndAnalysis() {
        String prompt = prompts.generatePrompt("Build a shopping cart", "{\"summary\":\"Cart\"}");
        assertTrue(prompt.contains("Build a shopping cart"));
        assertTrue(prompt.contains("{\"summary\":\"Cart\"}"));
        assertTrue(prompt.contains("\"files\""));
        assertTrue(prompt.contains("org.junit.jupiter:junit-jupiter:5.11.4"));
        assertTrue(prompt.contains("junit.jupiter"));
    }

    @Test
    void debugPrompt_includesFilesAndTestOutput() {
        List<GeneratedFile> files = List.of(new GeneratedFile("src/App.java", "class App {}"));
        String prompt = prompts.debugPrompt("Cart", files, "Compilation error on line 1");
        assertTrue(prompt.contains("src/App.java"));
        assertTrue(prompt.contains("class App {}"));
        assertTrue(prompt.contains("Compilation error on line 1"));
        assertTrue(prompt.contains("org.junit.jupiter:junit-jupiter"));
        assertTrue(prompt.contains("system state before vs. after mutations"));
    }

    @Test
    void docsPrompt_includesFilePathsAndMarkdownSchema() {
        List<GeneratedFile> files = List.of(new GeneratedFile("pom.xml", "<project/>"));
        String prompt = prompts.docsPrompt("Cart", "{}", files);
        assertTrue(prompt.contains("pom.xml"));
        assertTrue(prompt.contains("\"markdown\""));
    }

    @Test
    void fullStackDetection_addsSpringBootAndReactGuidanceOnlyForFullStackPrompts() {
        String libPrompt = prompts.generatePrompt("Build a Java 21 LRU Cache", "{}");
        assertTrue(!libPrompt.contains("FULL-STACK BACKEND REQUIREMENTS"));

        String fsPrompt = prompts.generatePrompt("Build a full-stack React and Spring Boot Task Management app with CRUD", "{}");
        assertTrue(fsPrompt.contains("FULL-STACK BACKEND REQUIREMENTS"));
        assertTrue(fsPrompt.contains("spring-boot-starter-data-jpa"));

        String fePrompt = prompts.generateFrontendPrompt("Build a full-stack React and Spring Boot Task Management app with CRUD", List.of());
        assertTrue(fePrompt.contains("frontend/index.html"));
        assertTrue(fePrompt.contains("frontend/src/App.jsx"));
        assertTrue(fePrompt.contains("fetch('./api/"));
    }
}
