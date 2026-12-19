package com.velqon.security;

import com.velqon.model.GeneratedFile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class SecurityScanner {

    private record Rule(String id, String message, Pattern pattern) {}

    private static final List<Rule> RULES = List.of(
            new Rule("CMD_EXEC", "Dangerous OS command execution (Runtime.exec / ProcessBuilder)",
                    Pattern.compile("Runtime\\.getRuntime\\(\\)\\.exec|new\\s+ProcessBuilder")),
            new Rule("HARDCODED_SECRET", "Possible hardcoded API key or private key",
                    Pattern.compile("sk-ant-[A-Za-z0-9_-]{10,}|AKIA[0-9A-Z]{16}|-----BEGIN (RSA |EC )?PRIVATE KEY-----")),
            new Rule("UNSAFE_DESER", "Unsafe Java deserialization (ObjectInputStream)",
                    Pattern.compile("new\\s+ObjectInputStream")),
            new Rule("SCRIPT_ENGINE", "Dynamic script evaluation (ScriptEngineManager)",
                    Pattern.compile("ScriptEngineManager")),
            new Rule("DOCKER_PRIVILEGED", "Privileged container or chmod 777 detected",
                    Pattern.compile("privileged:\\s*true|chmod\\s+777"))
    );

    public ScanResult scan(List<GeneratedFile> files) {
        if (files == null || files.isEmpty()) {
            return new ScanResult(false, "NOT_SCANNED", List.of("Security scan not run: no files to scan."));
        }
        List<String> findings = new ArrayList<>();
        for (GeneratedFile file : files) {
            String content = file.getContent() == null ? "" : file.getContent();
            for (Rule rule : RULES) {
                if (rule.pattern().matcher(content).find()) {
                    findings.add("[" + rule.id() + "] " + file.getPath() + ": " + rule.message());
                }
            }
        }
        String status = findings.isEmpty() ? "PASSED" : "FAILED";
        return new ScanResult(findings.isEmpty(), status, findings);
    }

    public record ScanResult(boolean passed, String status, List<String> findings) {
        public ScanResult(boolean passed, List<String> findings) {
            this(passed, passed ? "PASSED" : "FAILED", findings);
        }
    }
}
