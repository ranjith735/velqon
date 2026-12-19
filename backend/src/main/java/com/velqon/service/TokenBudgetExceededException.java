package com.velqon.service;

public class TokenBudgetExceededException extends RuntimeException {

    private final long dailyTokensUsed;
    private final long dailyTokensReserved;
    private final long dailyTokenLimit;
    private final long requestedTokens;
    private final String nextResetAt;
    private final String resetDisplay;

    public TokenBudgetExceededException(
            long dailyTokensUsed,
            long dailyTokensReserved,
            long dailyTokenLimit,
            long requestedTokens,
            String nextResetAt,
            String resetDisplay
    ) {
        super("Daily token budget exceeded (" + dailyTokensUsed + " used, "
                + dailyTokensReserved + " reserved / " + dailyTokenLimit + " limit). Resets " + resetDisplay + ".");
        this.dailyTokensUsed = dailyTokensUsed;
        this.dailyTokensReserved = dailyTokensReserved;
        this.dailyTokenLimit = dailyTokenLimit;
        this.requestedTokens = requestedTokens;
        this.nextResetAt = nextResetAt;
        this.resetDisplay = resetDisplay;
    }

    public long getDailyTokensUsed() { return dailyTokensUsed; }
    public long getDailyTokensReserved() { return dailyTokensReserved; }
    public long getDailyTokenLimit() { return dailyTokenLimit; }
    public long getRequestedTokens() { return requestedTokens; }
    public String getNextResetAt() { return nextResetAt; }
    public String getResetDisplay() { return resetDisplay; }
}
