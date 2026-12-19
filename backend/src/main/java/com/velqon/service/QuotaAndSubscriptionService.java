package com.velqon.service;

import com.velqon.config.VelqonProperties;
import com.velqon.model.UserDocument;
import com.velqon.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

@Service
public class QuotaAndSubscriptionService {

    private static final int MAX_LEDGER_ENTRIES = 30;

    private final UserRepository userRepository;
    private final VelqonProperties properties;
    private final MongoTemplate mongoTemplate;
    private final Clock clock;

    @Autowired
    public QuotaAndSubscriptionService(
            UserRepository userRepository,
            VelqonProperties properties,
            MongoTemplate mongoTemplate
    ) {
        this(userRepository, properties, mongoTemplate, Clock.systemUTC());
    }

    public QuotaAndSubscriptionService(
            UserRepository userRepository,
            VelqonProperties properties,
            MongoTemplate mongoTemplate,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.properties = properties;
        this.mongoTemplate = mongoTemplate;
        this.clock = clock;
    }

    public QuotaStatus getStatusForUsername(String username) {
        UserDocument user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + username));
        return buildStatus(normalizeForToday(user, false));
    }

    public synchronized QuotaStatus consumeExecutionCredit(String username, String projectId, String action) {
        UserDocument user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + username));
        user = normalizeForToday(user, true);

        String effectivePlan = resolveEffectivePlan(user);
        int limit = limitForPlan(effectivePlan);
        String todayStr = currentDateInZone().toString();

        if (mongoTemplate != null) {
            Query query = Query.query(Criteria.where("_id").is(user.getId())
                    .and("usageDateIst").is(todayStr)
                    .and("dailyExecutionsUsed").lt(limit));
            Update update = new Update()
                    .inc("dailyExecutionsUsed", 1)
                    .push("usageHistory")
                    .atPosition(0)
                    .slice(MAX_LEDGER_ENTRIES)
                    .value(new UserDocument.UsageLedgerEntry(Instant.now(clock), projectId, action, effectivePlan, 1));
            UserDocument updated = mongoTemplate.findAndModify(
                    query,
                    update,
                    FindAndModifyOptions.options().returnNew(true),
                    UserDocument.class
            );
            if (updated == null) {
                UserDocument latest = userRepository.findById(user.getId()).orElse(user);
                throw new QuotaExceededException(
                        latest.getDailyExecutionsUsed(), limit, effectivePlan, nextResetIso(), resetDisplayText());
            }
            return buildStatus(updated);
        }

        if (user.getDailyExecutionsUsed() >= limit) {
            throw new QuotaExceededException(
                    user.getDailyExecutionsUsed(), limit, effectivePlan, nextResetIso(), resetDisplayText());
        }
        user.setDailyExecutionsUsed(user.getDailyExecutionsUsed() + 1);
        List<UserDocument.UsageLedgerEntry> history = new ArrayList<>(
                user.getUsageHistory() == null ? List.of() : user.getUsageHistory());
        history.add(0, new UserDocument.UsageLedgerEntry(Instant.now(clock), projectId, action, effectivePlan, 1));
        if (history.size() > MAX_LEDGER_ENTRIES) {
            history = new ArrayList<>(history.subList(0, MAX_LEDGER_ENTRIES));
        }
        user.setUsageHistory(history);
        UserDocument saved = userRepository.save(user);
        return buildStatus(saved);
    }

    public boolean isBillingConfigured() {
        String provider = properties.getSubscription().getBillingProvider();
        String secret = properties.getSubscription().getBillingSecretKey();
        return provider != null && !provider.isBlank()
                && secret != null && !secret.isBlank() && !secret.startsWith("your-");
    }

    public boolean verifyWebhookSignature(String payload, String signatureHex) {
        String secret = properties.getSubscription().getBillingWebhookSecret();
        if (secret == null || secret.isBlank() || signatureHex == null || signatureHex.isBlank()) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(
                    expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                    signatureHex.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    public void applyVerifiedSubscriptionEvent(String username, String planTier, String billingCycle, String status, Instant expiresAt) {
        UserDocument user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + username));
        user.setPlanTier(planTier == null ? "FREE" : planTier.toUpperCase(Locale.ROOT));
        user.setBillingCycle(billingCycle == null ? "NONE" : billingCycle.toUpperCase(Locale.ROOT));
        user.setSubscriptionStatus(status == null ? "ACTIVE" : status.toUpperCase(Locale.ROOT));
        user.setSubscriptionExpiresAt(expiresAt);
        userRepository.save(user);
    }

    public List<PlanTierSpec> getAvailablePlans() {
        VelqonProperties.Subscription s = properties.getSubscription();
        return List.of(
                new PlanTierSpec("FREE", "Free Plan", s.getFreeDailyLimit(), 0, 0,
                        List.of("5 daily AI task executions", "Core AI workspace & sandbox testing", "Daily reset at 12:00 AM IST")),
                new PlanTierSpec("PRO", "Pro Developer", s.getProDailyLimit(), s.getProMonthlyPriceInr(), s.getProAnnualPriceInr(),
                        List.of(s.getProDailyLimit() + " daily AI task executions", "All configured multi-provider models", "Priority queue & full repair history")),
                new PlanTierSpec("TEAM", "Team Engineering", s.getTeamDailyLimit(), s.getTeamMonthlyPriceInr(), s.getTeamAnnualPriceInr(),
                        List.of(s.getTeamDailyLimit() + " daily AI task executions", "Shared team capacity & audit logs", "Extended context & deliverable exports"))
        );
    }

    private UserDocument normalizeForToday(UserDocument user, boolean persistIfChanged) {
        String todayStr = currentDateInZone().toString();
        boolean changed = false;

        if (!todayStr.equals(user.getUsageDateIst())) {
            user.setUsageDateIst(todayStr);
            user.setDailyExecutionsUsed(0);
            changed = true;
        }
        if (user.getSubscriptionExpiresAt() != null
                && user.getSubscriptionExpiresAt().isBefore(Instant.now(clock))
                && !"FREE".equalsIgnoreCase(user.getPlanTier())) {
            user.setPlanTier("FREE");
            user.setSubscriptionStatus("EXPIRED");
            user.setBillingCycle("NONE");
            changed = true;
        }
        if (changed && persistIfChanged) {
            return userRepository.save(user);
        }
        return user;
    }

    private String resolveEffectivePlan(UserDocument user) {
        if (user.getPlanTier() == null || !"ACTIVE".equalsIgnoreCase(user.getSubscriptionStatus())) {
            return "FREE";
        }
        return user.getPlanTier().toUpperCase(Locale.ROOT);
    }

    private int limitForPlan(String planTier) {
        return switch (planTier == null ? "FREE" : planTier.toUpperCase(Locale.ROOT)) {
            case "PRO" -> properties.getSubscription().getProDailyLimit();
            case "TEAM" -> properties.getSubscription().getTeamDailyLimit();
            default -> properties.getSubscription().getFreeDailyLimit();
        };
    }

    private QuotaStatus buildStatus(UserDocument user) {
        String plan = resolveEffectivePlan(user);
        int limit = limitForPlan(plan);
        int used = Math.max(0, user.getDailyExecutionsUsed());
        int remaining = Math.max(0, limit - used);
        return new QuotaStatus(
                plan,
                user.getBillingCycle() == null ? "NONE" : user.getBillingCycle(),
                user.getSubscriptionStatus() == null ? "ACTIVE" : user.getSubscriptionStatus(),
                used,
                limit,
                remaining,
                nextResetIso(),
                resetDisplayText(),
                isBillingConfigured(),
                properties.getSubscription().getBillingProvider(),
                user.getUsageHistory() == null ? List.of() : user.getUsageHistory(),
                getAvailablePlans()
        );
    }

    private ZoneId zone() {
        return ZoneId.of(properties.getSubscription().getTimezone());
    }

    private LocalDate currentDateInZone() {
        return Instant.now(clock).atZone(zone()).toLocalDate();
    }

    private String nextResetIso() {
        ZonedDateTime nextMidnight = currentDateInZone().plusDays(1).atStartOfDay(zone());
        return nextMidnight.toInstant().toString();
    }

    private String resetDisplayText() {
        return "Resets at 12:00 AM IST";
    }

    public record PlanTierSpec(
            String id,
            String name,
            int dailyLimit,
            int monthlyPriceInr,
            int annualPriceInr,
            List<String> features
    ) {}

    public record QuotaStatus(
            String planTier,
            String billingCycle,
            String subscriptionStatus,
            int dailyUsed,
            int dailyLimit,
            int remaining,
            String nextResetAt,
            String resetDisplay,
            boolean paymentGatewayConfigured,
            String billingProvider,
            List<UserDocument.UsageLedgerEntry> usageHistory,
            List<PlanTierSpec> plans
    ) {}
}
