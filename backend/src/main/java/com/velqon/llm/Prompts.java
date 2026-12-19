package com.velqon.llm;

import com.velqon.model.GeneratedFile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

@Component
public class Prompts {

    public boolean isFullStackRequirement(String requirement) {
        if (requirement == null) return false;
        String lower = requirement.toLowerCase();
        return lower.contains("full-stack") || lower.contains("fullstack")
                || lower.contains("react") || lower.contains("frontend")
                || lower.contains("web app") || lower.contains("rest api")
                || lower.contains("crud") || lower.contains("dashboard")
                || lower.contains("html");
    }

    public String analyzePrompt(String requirement) {
        String stackHint = isFullStackRequirement(requirement)
                ? "Spring Boot 3.4.1 (Java 21) REST API + React 18 frontend in src/main/resources/static/index.html"
                : "Java 21 + Maven + JUnit 5";
        return """
                You are a senior software architect.
                Analyze the following software requirement and produce a concise implementation plan.

                Requirement:
                %s

                Respond ONLY with a single valid JSON object `{ ... }` (no markdown, no extra text, never a root array).
                Every property key MUST be double-quoted and precede its value:
                {
                  "summary": "one-paragraph summary",
                  "entities": ["Entity1", "Entity2"],
                  "endpoints": ["GET /example", "POST /example"],
                  "techStack": "%s",
                  "plan": ["step 1", "step 2", "step 3"]
                }
                """.formatted(requirement, stackHint);
    }

    public String generatePrompt(String requirement, String analysisJson) {
        return generatePrompt(requirement, analysisJson, "");
    }

    public String generatePrompt(String requirement, String analysisJson, String retrievedContextBlock) {
        String fullStackInstructions = isFullStackRequirement(requirement)
                ? """
                FULL-STACK BACKEND REQUIREMENTS:
                - Target Spring Boot 3.4.1 + Java 21 (spring-boot-starter-web, spring-boot-starter-data-jpa, spring-boot-starter-validation, h2, spring-boot-starter-test).
                - Do NOT include pom.xml in your JSON output; VELQON provides the Spring Boot 3.4.1 + JPA + H2 pom.xml automatically. Output ONLY src/main/java/..., src/main/resources/application.properties, and src/test/java/... files.
                - Use base package com.velqon.generated.app with JPA @Entity, Spring Data JpaRepository, @RestController CRUD endpoints, @Valid DTOs, @RestControllerAdvice error handling, and @SpringBootTest + @AutoConfigureMockMvc tests covering CRUD, 400 validation, and 404 cases.
                - Configure src/main/resources/application.properties with persistent file-backed H2:
                  spring.datasource.url=jdbc:h2:file:./data/appdb;DB_CLOSE_ON_EXIT=FALSE
                  spring.datasource.driverClassName=org.h2.Driver
                  spring.jpa.hibernate.ddl-auto=update
                - Do NOT generate frontend files in this step; the React + Vite frontend will be generated next against your API.
                """
                : "";
        String contextSection = (retrievedContextBlock != null && !retrievedContextBlock.isBlank())
                ? "\nRetrieved Project Context:\n" + retrievedContextBlock + "\n"
                : "";
        return """
                You are a senior Java 21 engineer.
                Generate a complete, compilable, self-contained Maven project with JUnit 5 tests for this requirement.
                Keep dependencies minimal (use exact Maven coordinates org.junit.jupiter:junit-jupiter:5.11.4 with a hyphen, never 'junit.jupiter'; avoid external DB requirements in unit tests).
                Handle edge cases carefully (null/empty inputs, operator precedence and unary operators after operators/parentheses if parsing expressions, and consistent exception types between implementation and tests).
                Ensure JUnit 5 assertions match the system state at the exact point they execute (for example, check availability or conflicts BEFORE registering a booking, not after mutating state).
                %s%s
                Requirement:
                %s

                Analysis & Plan:
                %s

                Respond ONLY with a single valid JSON object `{ ... }` (every key double-quoted, no extra text):
                {
                  "testCommand": "mvn test",
                  "files": [
                    {
                      "path": "pom.xml",
                      "content": "..."
                    },
                    {
                      "path": "src/main/java/...",
                      "content": "..."
                    },
                    {
                      "path": "src/test/java/...",
                      "content": "..."
                    }
                  ]
                }
                """.formatted(fullStackInstructions, contextSection, requirement, analysisJson);
    }

    public String generateDomainPrompt(String requirement, String analysisJson) {
        return """
                You are a senior Java 21 Spring Boot engineer.
                Generate ONLY the persistence and application bootstrap layer for this requirement under backend/.
                Required files:
                1. backend/src/main/java/com/velqon/tasks/AppMain.java (@SpringBootApplication)
                2. backend/src/main/java/com/velqon/tasks/TaskItem.java (JPA @Entity with @Id @GeneratedValue, fields matching the requirement, getters/setters)
                3. backend/src/main/java/com/velqon/tasks/TaskRepo.java (Spring Data JpaRepository<TaskItem, Long>)
                4. backend/src/main/resources/application.properties with:
                   spring.datasource.url=jdbc:h2:file:./data/appdb;DB_CLOSE_ON_EXIT=FALSE
                   spring.datasource.driverClassName=org.h2.Driver
                   spring.jpa.hibernate.ddl-auto=update

                Requirement:
                %s

                Plan:
                %s

                Respond ONLY with a single valid JSON object `{ ... }`:
                {
                  "testCommand": "mvn test",
                  "files": [
                    { "path": "backend/src/main/java/com/velqon/tasks/AppMain.java", "content": "..." }
                  ]
                }
                """.formatted(requirement, analysisJson);
    }

    public String generateApiPrompt(String requirement, List<GeneratedFile> domainFiles) {
        String context = domainFiles.stream()
                .map(f -> "### " + f.getPath() + "\n" + f.getContent())
                .collect(Collectors.joining("\n\n"));
        return """
                You are a senior Java 21 Spring Boot engineer.
                Generate ONLY the REST API, validation DTO, and exception-handling layer under backend/ matching the Entity and Repository below.
                Required files:
                1. backend/src/main/java/com/velqon/tasks/TaskRequest.java (Java 21 record with jakarta.validation.constraints)
                2. backend/src/main/java/com/velqon/tasks/TaskController.java (@RestController @RequestMapping("/api/tasks") with GET list, GET by id, POST create -> 201, PUT update -> 200, DELETE -> 204)
                3. backend/src/main/java/com/velqon/tasks/GlobalErrorHandler.java (@RestControllerAdvice handling MethodArgumentNotValidException -> 400 and NoSuchElementException -> 404)

                Requirement:
                %s

                Domain Files:
                %s

                Respond ONLY with a single valid JSON object `{ ... }`:
                {
                  "testCommand": "mvn test",
                  "files": [
                    { "path": "backend/src/main/java/com/velqon/tasks/TaskController.java", "content": "..." }
                  ]
                }
                """.formatted(requirement, context);
    }

    public String generateBackendTestsPrompt(String requirement, List<GeneratedFile> backendFiles) {
        String context = backendFiles.stream()
                .filter(f -> f.getPath() != null
                        && f.getPath().endsWith(".java")
                        && !f.getPath().endsWith("AppMain.java")
                        && !f.getPath().endsWith("Repo.java")
                        && !f.getPath().endsWith("GlobalErrorHandler.java"))
                .map(f -> "### " + f.getPath() + "\n" + f.getContent())
                .collect(Collectors.joining("\n\n"));
        return """
                You are a senior Java 21 Spring Boot QA engineer.
                Generate ONLY backend/src/test/java/com/velqon/tasks/TaskWorkflowTest.java using @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT) and @Autowired TestRestTemplate.
                Write two @Test methods: verifyEndToEndTaskLifecycle() and verifyValidationAndMissingId(), covering create (201), list (200), update (200), delete (204), invalid payload (400), and missing id (404) against the exact endpoints and DTO fields below.

                Requirement:
                %s

                API Files:
                %s

                Respond ONLY with a single valid JSON object `{ ... }`:
                {
                  "testCommand": "mvn test",
                  "files": [
                    { "path": "backend/src/test/java/com/velqon/tasks/TaskWorkflowTest.java", "content": "..." }
                  ]
                }
                """.formatted(requirement, context);
    }

    public String generateFrontendPrompt(String requirement, List<GeneratedFile> backendFiles) {
        String apiContext = backendFiles.stream()
                .filter(f -> f.getPath() != null
                        && f.getPath().endsWith(".java")
                        && !f.getPath().contains("/test/")
                        && !f.getPath().endsWith("AppMain.java")
                        && !f.getPath().endsWith("Repo.java")
                        && !f.getPath().endsWith("GlobalErrorHandler.java"))
                .map(f -> "### " + f.getPath() + "\n" + f.getContent())
                .collect(Collectors.joining("\n\n"));
        if (apiContext.length() > 6000) {
            apiContext = apiContext.substring(0, 6000);
        }

        return """
                You are a senior React engineer.
                Build a responsive React 18 + Vite component UI under frontend/ for the REST APIs below.
                Rules:
                - Match the exact REST endpoints, HTTP methods, and JSON field names from the backend code below.
                - Always use RELATIVE fetch URLs (e.g. fetch('./api/tasks'), never '/api/tasks').
                - Do NOT include frontend/package.json or frontend/vite.config.js; VELQON provides them automatically.
                - Generate:
                  1. frontend/index.html (div#root + script type="module" src="/src/main.jsx")
                  2. frontend/src/main.jsx
                  3. frontend/src/App.jsx
                  4. frontend/src/components/TaskForm.jsx and frontend/src/components/TaskList.jsx (or domain-appropriate components)
                  5. README.md
                - Include clean CSS styling, loading state, error banner, empty state, and working create/list/update/delete controls.

                Requirement:
                %s

                Backend API Context:
                %s

                Respond ONLY with a single valid JSON object `{ ... }`:
                {
                  "testCommand": "mvn test",
                  "files": [
                    { "path": "frontend/src/App.jsx", "content": "..." }
                  ]
                }
                """.formatted(requirement, apiContext);
    }

    public String generateWithStrategyPrompt(
            String requirement,
            String analysisJson,
            String strategyLabel,
            String strategyGuidance
    ) {
        return generatePrompt(requirement, analysisJson) + """

                Architecture Strategy: %s
                Guidance: %s
                """.formatted(strategyLabel, strategyGuidance);
    }

    public String debugPrompt(String requirement, List<GeneratedFile> files, String testOutput) {
        return debugPrompt(requirement, files, testOutput, "");
    }

    public String debugPrompt(String requirement, List<GeneratedFile> files, String testOutput, String retrievedContextBlock) {
        String filesBlock = files.stream()
                .map(f -> "### " + f.getPath() + "\n" + f.getContent())
                .collect(Collectors.joining("\n\n"));
        String contextSection = (retrievedContextBlock != null && !retrievedContextBlock.isBlank())
                ? "\nRetrieved Project Context:\n" + retrievedContextBlock + "\n"
                : "";

        return """
                You are a senior Java 21 engineer debugging a failing Maven project.
                Fix the root cause of the compilation or test failures shown below (check Maven coordinates like org.junit.jupiter:junit-jupiter, unary operators, precedence, boundary checks, and whether test assertions match system state before vs. after mutations).

                Requirement:
                %s
                %s
                Current Files:
                %s

                Test / Build Output:
                %s

                Respond ONLY with valid JSON matching this exact schema (return the complete updated file list):
                {
                  "testCommand": "mvn test",
                  "files": [
                    {
                      "path": "relative/path/to/file",
                      "content": "full file content"
                    }
                  ]
                }
                """.formatted(requirement, contextSection, filesBlock, testOutput);
    }

    public String docsPrompt(String requirement, String analysisJson, List<GeneratedFile> files) {
        String fileList = files.stream()
                .map(GeneratedFile::getPath)
                .collect(Collectors.joining("\n- ", "- ", ""));

        return """
                You are a technical writer.
                Write clear project documentation in Markdown (overview, architecture, setup, API/usage, testing).

                Requirement:
                %s

                Analysis:
                %s

                Generated Files:
                %s

                Respond ONLY with valid JSON matching this exact schema:
                {
                  "markdown": "# Project Title\\n..."
                }
                """.formatted(requirement, analysisJson, fileList);
    }

    public String reviewPrompt(String requirement, List<GeneratedFile> files, String lastTestOutput) {
        String filesBlock = files.stream()
                .map(f -> "### " + f.getPath() + "\n" + f.getContent())
                .collect(Collectors.joining("\n\n"));

        return """
                Review the generated code and test results for correctness, edge cases, and security.

                Requirement:
                %s

                Generated Files:
                %s

                Test Output:
                %s

                Respond ONLY with valid JSON matching this exact schema:
                {
                  "approved": true,
                  "summary": "concise review summary",
                  "issues": ["issue 1 if any"],
                  "codeQualityScore": 8,
                  "architectureScore": 8,
                  "maintainabilityScore": 8
                }
                """.formatted(requirement, filesBlock, lastTestOutput == null ? "" : lastTestOutput);
    }
}
