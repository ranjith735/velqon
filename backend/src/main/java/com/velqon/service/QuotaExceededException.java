package com.velqon.service;

public class QuotaExceededException extends RuntimeException {

    private final int dailyUsed;
    private final int dailyLimit;
    private final String planTier;
    private final String nextResetAt;
    private final String resetDisplay;

    public QuotaExceededException(int dailyUsed, int dailyLimit, String planTier, String nextResetAt, String resetDisplay) {
        super("Daily free usage completed.");
        this.dailyUsed = dailyUsed;
        this.dailyLimit = dailyLimit;
        this.planTier = planTier;
        this.nextResetAt = nextResetAt;
        this.resetDisplay = resetDisplay;
    }

    public int getDailyUsed() { return dailyUsed; }
    public int getDailyLimit() { return dailyLimit; }
    public String getPlanTier() { return planTier; }
    public String getNextResetAt() { return nextResetAt; }
    public String getResetDisplay() { return resetDisplay; }
}
