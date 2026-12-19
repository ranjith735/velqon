package com.velqon.llm;

import com.velqon.model.GeneratedFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TargetedDebugHelperTest {

    private final TargetedDebugHelper helper = new TargetedDebugHelper();

    @Test
    void selectFailingFiles_returnsOnlyMatchingComponents() {
        List<GeneratedFile> files = List.of(
                new GeneratedFile("pom.xml", "<project/>"),
                new GeneratedFile("src/main/java/Item.java", "class Item {}"),
                new GeneratedFile("src/main/java/CartService.java", "class CartService {}"),
                new GeneratedFile("src/test/java/CartServiceTest.java", "class CartServiceTest {}")
        );

        String testOutput = "[ERROR] Failures:\n[ERROR]   CartServiceTest.applyDiscount:24 expected: <90.0> but was: <100.0>";
        List<GeneratedFile> selected = helper.selectFailingFiles(files, testOutput);

        assertEquals(2, selected.size());
        assertTrue(selected.stream().anyMatch(f -> f.getPath().endsWith("CartService.java")));
        assertTrue(selected.stream().anyMatch(f -> f.getPath().endsWith("CartServiceTest.java")));
        assertFalse(selected.stream().anyMatch(f -> f.getPath().endsWith("Item.java")));
    }

    @Test
    void mergeFiles_replacesPatchedAndKeepsUntouchedFiles() {
        List<GeneratedFile> existing = List.of(
                new GeneratedFile("pom.xml", "<project/>"),
                new GeneratedFile("src/Cart.java", "old")
        );
        List<GeneratedFile> patched = List.of(
                new GeneratedFile("src/Cart.java", "fixed")
        );

        List<GeneratedFile> merged = helper.mergeFiles(existing, patched);
        assertEquals(2, merged.size());
        assertEquals("<project/>", merged.get(0).getContent());
        assertEquals("fixed", merged.get(1).getContent());
    }

    @Test
    void trimMavenNoise_stripsDownloadProgressAndPreservesErrors() {
        String raw = """
                Progress (1): 12/45 kB
                Downloading from central: https://repo.maven.apache.org/maven2/foo.jar
                Downloaded from central: https://repo.maven.apache.org/maven2/foo.jar (45 kB at 100 kB/s)
                [ERROR] Failures:
                [ERROR]   CalculatorTest.addsNumbers:12 expected: <3> but was: <4>
                """;
        String trimmed = helper.trimMavenNoise(raw);
        assertFalse(trimmed.contains("Progress ("));
        assertFalse(trimmed.contains("Downloading from "));
        assertFalse(trimmed.contains("Downloaded from "));
        assertTrue(trimmed.contains("[ERROR] Failures:"));
        assertTrue(trimmed.contains("CalculatorTest.addsNumbers:12"));
    }
}
