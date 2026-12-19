package com.velqon.llm;

import com.velqon.model.GeneratedFile;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class TargetedDebugHelper {

    public List<GeneratedFile> selectFailingFiles(List<GeneratedFile> allFiles, String testOutput) {
        if (allFiles == null || allFiles.isEmpty() || testOutput == null || testOutput.isBlank()) {
            return allFiles == null ? List.of() : allFiles;
        }

        String lowerOutput = testOutput.toLowerCase(Locale.ROOT);
        List<GeneratedFile> selected = new ArrayList<>();

        for (GeneratedFile file : allFiles) {
            String path = file.getPath();
            String fileName = extractFileName(path);
            String baseName = stripExtension(fileName);

            boolean mentioned = lowerOutput.contains(fileName.toLowerCase(Locale.ROOT))
                    || (!baseName.isBlank() && lowerOutput.contains(baseName.toLowerCase(Locale.ROOT)));

            if (mentioned) {
                selected.add(file);
            }
        }

        // Fall back to all files if no specific component could be matched
        return selected.isEmpty() ? allFiles : selected;
    }

    public List<GeneratedFile> mergeFiles(List<GeneratedFile> existing, List<GeneratedFile> patched) {
        Map<String, GeneratedFile> merged = new LinkedHashMap<>();
        if (existing != null) {
            for (GeneratedFile f : existing) {
                merged.put(f.getPath(), f);
            }
        }
        if (patched != null) {
            for (GeneratedFile f : patched) {
                merged.put(f.getPath(), f);
            }
        }
        return new ArrayList<>(merged.values());
    }

    private String extractFileName(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    public String trimMavenNoise(String output) {
        if (output == null || output.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String line : output.split("\\R")) {
            if (line.startsWith("Progress (") || line.startsWith("Downloading from ") || line.startsWith("Downloaded from ")) {
                continue;
            }
            sb.append(line).append('\n');
        }
        String cleaned = sb.toString();
        return cleaned.length() > 4000 ? cleaned.substring(cleaned.length() - 4000) : cleaned;
    }
}
