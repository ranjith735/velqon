import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class SandboxServerTest {

    public static void main(String[] args) throws Exception {
        testValidJacocoCsv();
        testMissingJacocoCsv();
        testSymlinkOutsideWorkspaceRejected();
        testSymlinkParentDirOutsideWorkspaceRejected();
        testNonRegularFileRejected();
        testMavenOfflineEnforced();
        testMavenOfflineBypassRejected();
        testUnsupportedCommandsRejected();
        System.out.println("ALL_SANDBOX_SERVER_TESTS_PASSED=8");
    }

    private static void testValidJacocoCsv() throws Exception {
        Path root = Files.createTempDirectory("sbx-valid");
        try {
            Path jacocoDir = root.resolve("target/site/jacoco");
            Files.createDirectories(jacocoDir);
            Files.writeString(jacocoDir.resolve("jacoco.csv"), "GROUP,PACKAGE\n1,2\n");
            String csv = SandboxServer.readJacocoCsv(root);
            assertTrue(csv.contains("GROUP,PACKAGE"), "Valid CSV should be read");
        } finally {
            deleteTree(root);
        }
    }

    private static void testMissingJacocoCsv() throws Exception {
        Path root = Files.createTempDirectory("sbx-missing");
        try {
            String csv = SandboxServer.readJacocoCsv(root);
            assertTrue(csv.isEmpty(), "Missing CSV should return empty string");
        } finally {
            deleteTree(root);
        }
    }

    private static void testSymlinkOutsideWorkspaceRejected() throws Exception {
        Path outside = Files.createTempFile("sbx-secret", ".txt");
        Files.writeString(outside, "TOP_SECRET");
        Path root = Files.createTempDirectory("sbx-symlink");
        try {
            Path jacocoDir = root.resolve("target/site/jacoco");
            Files.createDirectories(jacocoDir);
            Files.createSymbolicLink(jacocoDir.resolve("jacoco.csv"), outside);
            assertThrows(IllegalArgumentException.class, () -> SandboxServer.readJacocoCsv(root),
                    "Symlink pointing outside workspace must be rejected");
        } finally {
            deleteTree(root);
            Files.deleteIfExists(outside);
        }
    }

    private static void testSymlinkParentDirOutsideWorkspaceRejected() throws Exception {
        Path outsideDir = Files.createTempDirectory("sbx-out-dir");
        Files.writeString(outsideDir.resolve("jacoco.csv"), "SECRET");
        Path root = Files.createTempDirectory("sbx-dir-link");
        try {
            Path siteDir = root.resolve("target/site");
            Files.createDirectories(siteDir);
            Files.createSymbolicLink(siteDir.resolve("jacoco"), outsideDir);
            assertThrows(IllegalArgumentException.class, () -> SandboxServer.readJacocoCsv(root),
                    "Symlinked parent dir pointing outside workspace must be rejected");
        } finally {
            deleteTree(root);
            deleteTree(outsideDir);
        }
    }

    private static void testNonRegularFileRejected() throws Exception {
        Path root = Files.createTempDirectory("sbx-nonreg");
        try {
            Path dirAsCsv = root.resolve("target/site/jacoco/jacoco.csv");
            Files.createDirectories(dirAsCsv);
            assertThrows(IllegalArgumentException.class, () -> SandboxServer.readJacocoCsv(root),
                    "Directory at jacoco.csv must be rejected as non-regular file");
        } finally {
            deleteTree(root);
        }
    }

    private static void testMavenOfflineEnforced() {
        assertEquals(List.of("mvn", "-o", "test"), SandboxServer.parseAndValidateCommand(null));
        assertEquals(List.of("mvn", "-o", "test"), SandboxServer.parseAndValidateCommand("mvn test"));
        assertEquals(List.of("mvn", "-o", "test"), SandboxServer.parseAndValidateCommand("mvn -o test"));
        assertEquals(List.of("mvn", "-o", "-q", "jacoco:prepare-agent", "test"),
                SandboxServer.parseAndValidateCommand("mvn -q jacoco:prepare-agent test"));
    }

    private static void testMavenOfflineBypassRejected() {
        assertThrows(IllegalArgumentException.class, () -> SandboxServer.parseAndValidateCommand("mvn -Doffline=false test"));
        assertThrows(IllegalArgumentException.class, () -> SandboxServer.parseAndValidateCommand("mvn -Dmaven.repo.local=/tmp/evil test"));
        assertThrows(IllegalArgumentException.class, () -> SandboxServer.parseAndValidateCommand("mvn --settings /tmp/s.xml test"));
    }

    private static void testUnsupportedCommandsRejected() {
        assertThrows(IllegalArgumentException.class, () -> SandboxServer.parseAndValidateCommand("bash -c id"));
        assertThrows(IllegalArgumentException.class, () -> SandboxServer.parseAndValidateCommand("mvn test && curl evil"));
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEquals(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    private static void assertThrows(Class<? extends Throwable> type, Runnable r, String msg) {
        try {
            r.run();
        } catch (Throwable t) {
            if (type.isInstance(t)) return;
            throw new AssertionError(msg + " (got " + t.getClass() + ")", t);
        }
        throw new AssertionError(msg + " (did not throw)");
    }

    private static void assertThrows(Class<? extends Throwable> type, Runnable r) {
        assertThrows(type, r, "Expected " + type.getSimpleName());
    }

    private static void deleteTree(Path dir) throws Exception {
        if (!Files.exists(dir)) return;
        try (var s = Files.walk(dir)) {
            s.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        }
    }
}
