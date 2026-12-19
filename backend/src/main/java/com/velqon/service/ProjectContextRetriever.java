package com.velqon.service;

import com.velqon.model.ExecutionContext;
import com.velqon.model.GeneratedFile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class ProjectContextRetriever {

    private static final int MAX_RETRIEVED_FILES = 12;
    private static final Pattern MAVEN_DEP_PATTERN = Pattern.compile(
            "<dependency>\\s*<groupId>([^<]+)</groupId>\\s*<artifactId>([^<]+)</artifactId>(?:\\s*<version>([^<]+)</version>)?",
            Pattern.DOTALL
    );
    private static final Pattern IMPORT_PATTERN = Pattern.compile("^\\s*import\\s+([a-zA-Z0-9_.]+);", Pattern.MULTILINE);

    public void populateContext(ExecutionContext ctx, String requirement, List<GeneratedFile> availableFiles) {
        List<GeneratedFile> files = availableFiles == null ? List.of() : availableFiles;
        List<String> structure = files.stream()
                .map(GeneratedFile::getPath)
                .filter(Objects::nonNull)
                .sorted()
                .toList();
        ctx.setProjectStructure(new ArrayList<>(structure));

        if (files.isEmpty()) {
            ctx.setRetrievedFiles(new ArrayList<>());
            ctx.setDependencies(new ArrayList<>());
            ctx.setRetrievalNotes(new ArrayList<>(List.of(
                    "Greenfield project: 0 pre-existing files present; context derived from requirement."
            )));
            return;
        }

        Set<String> keywords = extractKeywords(requirement);
        List<String> deps = extractDependencies(files);
        ctx.setDependencies(deps);

        List<ScoredFile> scored = new ArrayList<>();
        for (GeneratedFile file : files) {
            String path = file.getPath() == null ? "" : file.getPath();
            String content = file.getContent() == null ? "" : file.getContent();
            int score = 0;
            List<String> reasons = new ArrayList<>();

            String lowerPath = path.toLowerCase(Locale.ROOT);
            if (lowerPath.endsWith("pom.xml") || lowerPath.endsWith("package.json") || lowerPath.endsWith("application.yml")) {
                score += 50;
                reasons.add("build/config manifest");
            }
            String lowerContent = content.toLowerCase(Locale.ROOT);
            int kwMatches = 0;
            for (String kw : keywords) {
                if (lowerPath.contains(kw) || lowerContent.contains(kw)) {
                    kwMatches++;
                }
            }
            if (kwMatches > 0) {
                score += kwMatches * 10;
                reasons.add("keyword matches (" + kwMatches + ")");
            }
            Matcher imp = IMPORT_PATTERN.matcher(content);
            if (imp.find()) {
                score += 5;
                reasons.add("java source imports");
            }
            if (reasons.isEmpty()) {
                reasons.add("project structure scan");
            }
            int sizeBytes = content.getBytes(StandardCharsets.UTF_8).length;
            scored.add(new ScoredFile(new ExecutionContext.RetrievedFileRef(path, String.join(", ", reasons), sizeBytes), score));
        }

        scored.sort(Comparator.comparingInt(ScoredFile::score).reversed()
                .thenComparing(sf -> sf.ref().path()));

        List<ExecutionContext.RetrievedFileRef> selected = scored.stream()
                .limit(MAX_RETRIEVED_FILES)
                .map(ScoredFile::ref)
                .toList();
        ctx.setRetrievedFiles(new ArrayList<>(selected));
        ctx.setRetrievalNotes(new ArrayList<>(List.of(
                "Inspected " + selected.size() + " of " + files.size() + " project files."
        )));
    }

    List<String> extractDependencies(List<GeneratedFile> files) {
        Set<String> deps = new LinkedHashSet<>();
        for (GeneratedFile file : files) {
            if (file.getPath() != null && file.getPath().endsWith("pom.xml") && file.getContent() != null) {
                Matcher m = MAVEN_DEP_PATTERN.matcher(file.getContent());
                while (m.find()) {
                    String coord = m.group(1).trim() + ":" + m.group(2).trim();
                    if (m.group(3) != null && !m.group(3).isBlank()) {
                        coord += ":" + m.group(3).trim();
                    }
                    deps.add(coord);
                }
            }
        }
        return new ArrayList<>(deps);
    }

    private Set<String> extractKeywords(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        Set<String> stop = Set.of("the", "and", "with", "for", "that", "this", "from", "into", "java", "build", "create");
        Set<String> kws = new LinkedHashSet<>();
        for (String token : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (token.length() >= 3 && !stop.contains(token)) {
                kws.add(token);
            }
        }
        return kws;
    }

    public String buildContextBlock(
            List<GeneratedFile> availableFiles,
            List<ExecutionContext.RetrievedFileRef> refs,
            int maxChars
    ) {
        if (availableFiles == null || availableFiles.isEmpty() || refs == null || refs.isEmpty() || maxChars <= 0) {
            return "";
        }
        Map<String, GeneratedFile> byPath = new LinkedHashMap<>();
        for (GeneratedFile f : availableFiles) {
            if (f != null && f.getPath() != null) {
                byPath.put(f.getPath(), f);
            }
        }
        StringBuilder sb = new StringBuilder();
        int perFileCap = Math.max(800, maxChars / Math.max(1, Math.min(refs.size(), 6)));
        for (ExecutionContext.RetrievedFileRef ref : refs) {
            String path = ref.path();
            if (path == null || isSensitivePath(path)) {
                continue;
            }
            GeneratedFile file = byPath.get(path);
            if (file == null || file.getContent() == null) {
                continue;
            }
            String content = file.getContent();
            if (content.length() > perFileCap) {
                content = content.substring(0, perFileCap) + "\n... [truncated]";
            }
            String entry = "### " + path + "\n" + content + "\n\n";
            if (sb.length() + entry.length() > maxChars) {
                break;
            }
            sb.append(entry);
        }
        return sb.toString().trim();
    }

    private boolean isSensitivePath(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".env") || lower.contains(".env.")
                || lower.endsWith(".pem") || lower.endsWith(".key")
                || lower.contains("secrets") || lower.contains("credentials");
    }

    private record ScoredFile(ExecutionContext.RetrievedFileRef ref, int score) {}
}
