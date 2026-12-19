package com.velqon.service;

import com.velqon.config.VelqonProperties;
import com.velqon.llm.ModelProviderRegistry;
import com.velqon.model.UserDocument;
import com.velqon.repository.UserRepository;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class QuotaAndSubscriptionServiceTest {

    private static UserRepository inMemoryUserRepo(Map<String, UserDocument> store) {
        return (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[]{UserRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        UserDocument u = (UserDocument) args[0];
                        if (u.getId() == null) u.setId("u-" + u.getUsername());
                        store.put(u.getUsername(), u);
                        yield u;
                    }
                    case "findFirstByUsername", "findByUsername" ->
                            Optional.ofNullable(store.get(args[0]));
                    case "findById" -> store.values().stream()
                            .filter(u -> u.getId().equals(args[0]))
                            .findFirst();
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
    }

    @Test
    void freePlanEnforcesFiveDailyExecutionsAndResetsAtMidnightIst() {
        Map<String, UserDocument> store = new ConcurrentHashMap<>();
        UserDocument user = new UserDocument();
        user.setId("u1");
        user.setUsername("alice");
        store.put("alice", user);

        // 2026-12-15T18:29:00Z == 2026-12-15 23:59:00 IST
        AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-15T18:29:00Z"));
        Clock mutableClock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return nowRef.get(); }
        };

        VelqonProperties props = new VelqonProperties();
        QuotaAndSubscriptionService service = new QuotaAndSubscriptionService(inMemoryUserRepo(store), props, null, mutableClock);

        for (int i = 1; i <= 5; i++) {
            QuotaAndSubscriptionService.QuotaStatus st = service.consumeExecutionCredit("alice", "p1", "RUN_MULTI");
            assertEquals(i, st.dailyUsed());
            assertEquals(5 - i, st.remaining());
        }

        QuotaExceededException ex = assertThrows(QuotaExceededException.class,
                () -> service.consumeExecutionCredit("alice", "p1", "RUN_MULTI"));
        assertEquals(5, ex.getDailyUsed());
        assertEquals("Resets at 12:00 AM IST", ex.getResetDisplay());

        // Advance 2 minutes past midnight IST -> 2026-12-16 00:01:00 IST
        nowRef.set(Instant.parse("2026-12-15T18:31:00Z"));
        QuotaAndSubscriptionService.QuotaStatus afterReset = service.consumeExecutionCredit("alice", "p2", "CHAT");
        assertEquals(1, afterReset.dailyUsed());
        assertEquals(4, afterReset.remaining());
    }

    @Test
    void expiredSubscriptionDowngradesToFreeAndWebhookRequiresValidHmac() throws Exception {
        Map<String, UserDocument> store = new ConcurrentHashMap<>();
        UserDocument user = new UserDocument();
        user.setId("u1");
        user.setUsername("alice");
        user.setPlanTier("PRO");
        user.setSubscriptionStatus("ACTIVE");
        user.setSubscriptionExpiresAt(Instant.parse("2026-12-10T00:00:00Z"));
        store.put("alice", user);

        VelqonProperties props = new VelqonProperties();
        props.getSubscription().setBillingWebhookSecret("whsec_test_secret_123456");
        Clock fixed = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC);

        QuotaAndSubscriptionService service = new QuotaAndSubscriptionService(inMemoryUserRepo(store), props, null, fixed);
        QuotaAndSubscriptionService.QuotaStatus status = service.getStatusForUsername("alice");
        assertEquals("FREE", status.planTier());
        assertEquals(5, status.dailyLimit());

        String payload = "{\"username\":\"alice\",\"planTier\":\"PRO\",\"billingCycle\":\"MONTHLY\",\"status\":\"ACTIVE\"}";
        assertFalse(service.verifyWebhookSignature(payload, "invalid-sig"));
        assertFalse(service.verifyWebhookSignature(payload, ""));

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_test_secret_123456".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        assertTrue(service.verifyWebhookSignature(payload, sig));

        service.applyVerifiedSubscriptionEvent("alice", "PRO", "MONTHLY", "ACTIVE", Instant.parse("2027-01-15T00:00:00Z"));
        assertEquals("PRO", service.getStatusForUsername("alice").planTier());
        assertEquals(50, service.getStatusForUsername("alice").dailyLimit());
    }

    @Test
    void modelProviderRegistry_reportsOnlyActuallyConfiguredProviders() {
        VelqonProperties props = new VelqonProperties();
        props.getLlm().setProvider("gemini");
        props.getGemini().setApiKey("real-gemini-key-example");
        props.getAnthropic().setApiKey("your-anthropic-api-key-here");

        ModelProviderRegistry registry = new ModelProviderRegistry(props);
        var list = registry.listProviders();
        assertTrue(list.stream().anyMatch(p -> p.id().equals("gemini") && p.configured() && p.active()));
        assertTrue(list.stream().anyMatch(p -> p.id().equals("anthropic") && !p.configured()));
        assertTrue(list.stream().anyMatch(p -> p.id().equals("openai") && !p.configured()));
    }
}
