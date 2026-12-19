package com.velqon.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "users")
public class UserDocument {

    @Id
    private String id;
    private String username;
    private String email;
    private String passwordHash;
    private String role = "STUDENT";
    private long tokensUsed = 0;
    private long tokenLimit = 100_000;
    private long dailyTokensUsed = 0;
    private long dailyTokensReserved = 0;
    private long dailyTokenLimit = 100_000;
    private String tokenBudgetDateIst;
    private String planTier = "FREE";
    private String billingCycle = "NONE";
    private String subscriptionStatus = "ACTIVE";
    private Instant subscriptionExpiresAt;
    private int dailyExecutionsUsed = 0;
    private String usageDateIst;
    private List<UsageLedgerEntry> usageHistory = new ArrayList<>();
    private Instant createdAt = Instant.now();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public long getTokensUsed() { return tokensUsed; }
    public void setTokensUsed(long tokensUsed) { this.tokensUsed = tokensUsed; }

    public long getTokenLimit() { return tokenLimit; }
    public void setTokenLimit(long tokenLimit) { this.tokenLimit = tokenLimit; }

    public long getDailyTokensUsed() { return dailyTokensUsed; }
    public void setDailyTokensUsed(long dailyTokensUsed) { this.dailyTokensUsed = dailyTokensUsed; }

    public long getDailyTokensReserved() { return dailyTokensReserved; }
    public void setDailyTokensReserved(long dailyTokensReserved) { this.dailyTokensReserved = dailyTokensReserved; }

    public long getDailyTokenLimit() { return dailyTokenLimit; }
    public void setDailyTokenLimit(long dailyTokenLimit) { this.dailyTokenLimit = dailyTokenLimit; }

    public String getTokenBudgetDateIst() { return tokenBudgetDateIst; }
    public void setTokenBudgetDateIst(String tokenBudgetDateIst) { this.tokenBudgetDateIst = tokenBudgetDateIst; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public String getPlanTier() { return planTier; }
    public void setPlanTier(String planTier) { this.planTier = planTier; }

    public String getBillingCycle() { return billingCycle; }
    public void setBillingCycle(String billingCycle) { this.billingCycle = billingCycle; }

    public String getSubscriptionStatus() { return subscriptionStatus; }
    public void setSubscriptionStatus(String subscriptionStatus) { this.subscriptionStatus = subscriptionStatus; }

    public Instant getSubscriptionExpiresAt() { return subscriptionExpiresAt; }
    public void setSubscriptionExpiresAt(Instant subscriptionExpiresAt) { this.subscriptionExpiresAt = subscriptionExpiresAt; }

    public int getDailyExecutionsUsed() { return dailyExecutionsUsed; }
    public void setDailyExecutionsUsed(int dailyExecutionsUsed) { this.dailyExecutionsUsed = dailyExecutionsUsed; }

    public String getUsageDateIst() { return usageDateIst; }
    public void setUsageDateIst(String usageDateIst) { this.usageDateIst = usageDateIst; }

    public List<UsageLedgerEntry> getUsageHistory() { return usageHistory; }
    public void setUsageHistory(List<UsageLedgerEntry> usageHistory) { this.usageHistory = usageHistory; }

    public record UsageLedgerEntry(Instant timestamp, String projectId, String action, String planTier, int credits) {}
}
