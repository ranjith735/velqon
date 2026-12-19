package com.velqon.sandbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.config.VelqonProperties;
import com.velqon.model.GeneratedFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SandboxRunnerTest {

    @TempDir
    Path tempRoot;

    private VelqonProperties props;
    private SandboxRunner sandboxRunner;

    @BeforeEach
    void setUp() {
        props = new VelqonProperties();
        props.getSandbox().setRootDir(tempRoot.toString());
        props.getSandbox().setUrl("http://sandbox:8090");
        props.getSandbox().setAuthToken("test-sandbox-auth-token-24-bytes!!");
        sandboxRunner = new SandboxRunner(props, new ObjectMapper());
    }

    @Test
    void writeProjectFiles_writesInsideIsolatedDirectory() throws Exception {
        List<GeneratedFile> files = List.of(
                new GeneratedFile("pom.xml", "<project/>"),
                new GeneratedFile("src/main/java/Cart.java", "class Cart {}")
        );

        Path projectDir = sandboxRunner.writeProjectFiles("proj-123", files);
        assertTrue(projectDir.startsWith(tempRoot.toAbsolutePath().normalize()));
        assertEquals("<project/>", Files.readString(projectDir.resolve("pom.xml")));
        assertEquals("class Cart {}", Files.readString(projectDir.resolve("src/main/java/Cart.java")));
    }

    @Test
    void writeProjectFiles_rejectsPathEscape() {
        List<GeneratedFile> files = List.of(new GeneratedFile("../escape.txt", "bad"));
        assertThrows(IllegalArgumentException.class, () -> sandboxRunner.writeProjectFiles("proj-123", files));
    }

    @Test
    void resolveProjectDir_rejectsInvalidProjectId() {
        assertThrows(IllegalArgumentException.class, () -> sandboxRunner.resolveProjectDir("../other"));
        assertThrows(IllegalArgumentException.class, () -> sandboxRunner.resolveProjectDir("bad id"));
    }

    @Test
    void parseAndValidateCommand_allowsSafeCommandsAndRejectsInjection() {
        assertEquals(List.of("mvn", "test"), sandboxRunner.parseAndValidateCommand("mvn test"));
        assertEquals(List.of("npm", "test"), sandboxRunner.parseAndValidateCommand("npm test"));
        assertThrows(IllegalArgumentException.class, () -> sandboxRunner.parseAndValidateCommand("mvn test && rm -rf /"));
        assertThrows(IllegalArgumentException.class, () -> sandboxRunner.parseAndValidateCommand("bash -c id"));
        assertThrows(IllegalArgumentException.class, () -> sandboxRunner.parseAndValidateCommand("mvn test; whoami"));
    }

    @Test
    void runTests_executesAgainstRemoteSandboxWithAuthHeader() {
        AtomicReference<String> capturedToken = new AtomicReference<>();
        SandboxRunner remoteRunner = new SandboxRunner(props, new ObjectMapper(), req -> {
            capturedToken.set(req.headers().firstValue("X-Sandbox-Token").orElse(""));
            return new SandboxRunner.RawResponse(
                    200,
                    "{\"passed\":true,\"exitCode\":0,\"output\":\"OK\",\"durationMs\":42,\"jacocoCsv\":\"H\\n1,2,3,4,5,6,7,2,8\"}"
            );
        });

        SandboxRunner.RunResult res = remoteRunner.runTests(
                "proj-1",
                List.of(new GeneratedFile("pom.xml", "<project/>")),
                "mvn test"
        );

        assertTrue(res.passed());
        assertEquals(0, res.exitCode());
        assertEquals("OK", res.output());
        assertTrue(res.jacocoCsv().contains("2,8"));
        assertEquals("test-sandbox-auth-token-24-bytes!!", capturedToken.get());
    }

    @Test
    void runTests_failsClosedWhenSandboxNotConfigured() {
        props.getSandbox().setUrl("");
        SandboxRunner unconfigured = new SandboxRunner(props, new ObjectMapper(), req -> {
            throw new AssertionError("Should not invoke transport when unconfigured");
        });

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                unconfigured.runTests("proj-1", List.of(new GeneratedFile("pom.xml", "<project/>")), "mvn test"));
        assertTrue(ex.getMessage().contains("Local backend execution is disabled"));
    }

    @Test
    void runTests_failsClosedWhenSandboxUnavailableAndRedactsToken() {
        SandboxRunner failing = new SandboxRunner(props, new ObjectMapper(), req -> {
            throw new IOException("Connection refused with token test-sandbox-auth-token-24-bytes!!");
        });

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                failing.runTests("proj-1", List.of(new GeneratedFile("pom.xml", "<project/>")), "mvn test"));
        assertTrue(ex.getMessage().contains("Isolated sandbox unavailable"));
        assertFalse(ex.getMessage().contains("test-sandbox-auth-token-24-bytes!!"));
    }

    @Test
    void cleanupProjectDir_deletesWorkspace() throws Exception {
        Path projectDir = sandboxRunner.writeProjectFiles("proj-clean", List.of(new GeneratedFile("pom.xml", "<project/>")));
        assertTrue(Files.exists(projectDir));
        sandboxRunner.cleanupProjectDir("proj-clean");
        assertFalse(Files.exists(projectDir));
    }

    @Test
    void deleteWorkspace_sendsAuthenticatedDeleteRequest() {
        AtomicReference<String> capturedUri = new AtomicReference<>();
        AtomicReference<String> capturedToken = new AtomicReference<>();
        SandboxRunner runner = new SandboxRunner(props, new ObjectMapper(), req -> {
            capturedUri.set(req.uri().toString());
            capturedToken.set(req.headers().firstValue("X-Sandbox-Token").orElse(""));
            return new SandboxRunner.RawResponse(200, "{\"projectId\":\"proj-del\",\"deleted\":true}");
        });

        runner.deleteWorkspace("proj-del");
        assertEquals("http://sandbox:8090/workspace/delete", capturedUri.get());
        assertEquals("test-sandbox-auth-token-24-bytes!!", capturedToken.get());
    }

    @Test
    void deleteWorkspace_rejectsTraversalProjectId() {
        assertThrows(IllegalArgumentException.class, () -> sandboxRunner.deleteWorkspace("../other"));
    }
}
