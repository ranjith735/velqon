package com.velqon.evaluation;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/evaluate")
public class EvaluationController {

    private final EvaluationService evaluationService;

    public EvaluationController(EvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @PostMapping
    public EvaluationReport evaluate(
            @RequestParam(defaultValue = "1") int k,
            @RequestParam(defaultValue = "15") int limit,
            @RequestParam(required = false) List<String> ids
    ) {
        validateParams(k, limit);
        List<BenchmarkCase> cases = evaluationService.loadBenchmarks(limit);
        if (ids != null && !ids.isEmpty()) {
            cases = cases.stream().filter(c -> ids.contains(c.id())).toList();
            if (cases.isEmpty()) {
                throw new IllegalArgumentException("No matching benchmark IDs found.");
            }
        }
        return evaluationService.runEvaluation(cases, k);
    }

    @PostMapping("/csv")
    public ResponseEntity<byte[]> evaluateCsv(
            @RequestParam(defaultValue = "1") int k,
            @RequestParam(defaultValue = "15") int limit
    ) {
        validateParams(k, limit);
        List<BenchmarkCase> cases = evaluationService.loadBenchmarks(limit);
        EvaluationReport report = evaluationService.runEvaluation(cases, k);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"results.csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(report.toCsv().getBytes(StandardCharsets.UTF_8));
    }

    private void validateParams(int k, int limit) {
        if (k < 1 || k > 5) {
            throw new IllegalArgumentException("Parameter k must be between 1 and 5.");
        }
        if (limit < 1 || limit > 15) {
            throw new IllegalArgumentException("Parameter limit must be between 1 and 15.");
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }
}
