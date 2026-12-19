package com.velqon.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.velqon.service.QuotaAndSubscriptionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/subscription")
public class SubscriptionController {

    private final QuotaAndSubscriptionService subscriptionService;
    private final ObjectMapper objectMapper;

    public SubscriptionController(QuotaAndSubscriptionService subscriptionService, ObjectMapper objectMapper) {
        this.subscriptionService = subscriptionService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/status")
    public QuotaAndSubscriptionService.QuotaStatus status(Authentication auth) {
        return subscriptionService.getStatusForUsername(auth.getName());
    }

    @PostMapping("/checkout")
    public ResponseEntity<Map<String, Object>> checkout(
            Authentication auth,
            @RequestBody CheckoutRequest request
    ) {
        if (!subscriptionService.isBillingConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "configured", false,
                    "error", "Payment gateway is not configured on the server. Configure BILLING_PROVIDER and credentials to enable upgrades."
            ));
        }
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(Map.of(
                "configured", true,
                "error", "External checkout session creation must be completed via configured provider SDK."
        ));
    }

    @PostMapping("/webhook")
    public ResponseEntity<Map<String, Object>> webhook(
            @RequestHeader(value = "X-Webhook-Signature", required = false) String signature,
            @RequestBody String rawPayload
    ) {
        if (!subscriptionService.verifyWebhookSignature(rawPayload, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid webhook signature."));
        }
        try {
            JsonNode node = objectMapper.readTree(rawPayload);
            String username = node.path("username").asText("");
            String planTier = node.path("planTier").asText("FREE");
            String billingCycle = node.path("billingCycle").asText("MONTHLY");
            String status = node.path("status").asText("ACTIVE");
            String expStr = node.path("expiresAt").asText("");
            Instant expiresAt = expStr.isBlank() ? null : Instant.parse(expStr);
            subscriptionService.applyVerifiedSubscriptionEvent(username, planTier, billingCycle, status, expiresAt);
            return ResponseEntity.ok(Map.of("processed", true));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Malformed webhook payload: " + e.getMessage()));
        }
    }

    public record CheckoutRequest(String planTier, String billingCycle) {}
}
