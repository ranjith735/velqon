package com.velqon.security;

import com.velqon.model.GeneratedFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SecurityScannerTest {

    private final SecurityScanner scanner = new SecurityScanner();

    @Test
    void scan_passesCleanJavaFiles() {
        List<GeneratedFile> files = List.of(
                new GeneratedFile("src/Cart.java", "public class Cart { public int total() { return 0; } }")
        );
        SecurityScanner.ScanResult result = scanner.scan(files);
        assertTrue(result.passed());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void scan_flagsCommandExecAndHardcodedSecrets() {
        List<GeneratedFile> files = List.of(
                new GeneratedFile("src/Bad.java", "Runtime.getRuntime().exec(\"id\"); String k = \"sk-ant-1234567890abcdef\";")
        );
        SecurityScanner.ScanResult result = scanner.scan(files);
        assertFalse(result.passed());
        assertEquals("FAILED", result.status());
        assertEquals(2, result.findings().size());
    }

    @Test
    void scan_emptyFilesReportsNotScanned() {
        SecurityScanner.ScanResult result = scanner.scan(List.of());
        assertFalse(result.passed());
        assertEquals("NOT_SCANNED", result.status());
    }
}
