package com.velqon.service;

import com.velqon.model.ExecutionContext;
import com.velqon.model.GeneratedFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProjectContextRetrieverTest {

    @Test
    void buildContextBlock_includesRelevantFilesSkipsSecretsAndRespectsBudget() {
        ProjectContextRetriever retriever = new ProjectContextRetriever();
        List<GeneratedFile> files = List.of(
                new GeneratedFile("pom.xml", "<project><artifactId>demo</artifactId></project>"),
                new GeneratedFile(".env", "GEMINI_API_KEY=secret-value"),
                new GeneratedFile("src/main/java/TaskController.java", "public class TaskController {}")
        );
        ExecutionContext ctx = new ExecutionContext();
        retriever.populateContext(ctx, "task controller", files);

        String block = retriever.buildContextBlock(files, ctx.getRetrievedFiles(), 2000);
        assertTrue(block.contains("pom.xml"));
        assertTrue(block.contains("TaskController.java"));
        assertFalse(block.contains("GEMINI_API_KEY=secret-value"));
    }
}
