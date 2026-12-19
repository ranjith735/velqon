package com.velqon.controller;

import com.velqon.model.ConversationDocument;
import com.velqon.model.GeneratedFile;
import com.velqon.service.ConversationService;
import com.velqon.service.QuotaExceededException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @GetMapping
    public ConversationService.ConversationPage list(
            @RequestParam(required = false) String projectId,
            @RequestParam(required = false) Boolean archived,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return conversationService.list(projectId, archived, q, page, size);
    }

    @GetMapping("/{id}")
    public ConversationDocument get(@PathVariable String id) {
        return conversationService.get(id);
    }

    @PostMapping
    public ConversationDocument sendMessage(@RequestBody SendMessageRequest request) {
        return conversationService.sendMessage(
                request.conversationId(),
                request.projectId(),
                request.message(),
                request.attachedFiles()
        );
    }

    @PutMapping("/{id}/archive")
    public ConversationDocument archive(@PathVariable String id, @RequestBody Map<String, Boolean> body) {
        boolean archived = body != null && Boolean.TRUE.equals(body.get("archived"));
        return conversationService.archive(id, archived);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable String id) {
        conversationService.delete(id);
        return ResponseEntity.ok(Map.of("deleted", true, "id", id));
    }

    @ExceptionHandler(QuotaExceededException.class)
    public ResponseEntity<Map<String, Object>> handleQuotaExceeded(QuotaExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).body(Map.of(
                "error", ex.getMessage(),
                "code", "DAILY_QUOTA_EXCEEDED",
                "dailyUsed", ex.getDailyUsed(),
                "dailyLimit", ex.getDailyLimit(),
                "planTier", ex.getPlanTier(),
                "nextResetAt", ex.getNextResetAt(),
                "resetDisplay", ex.getResetDisplay()
        ));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> handleBadRequest(RuntimeException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    public record SendMessageRequest(
            String conversationId,
            String projectId,
            String message,
            List<GeneratedFile> attachedFiles
    ) {}
}
