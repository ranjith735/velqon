package com.velqon.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "velqon")
public class VelqonProperties {

    private Llm llm = new Llm();
    private Anthropic anthropic = new Anthropic();
    private Gemini gemini = new Gemini();
    private Sandbox sandbox = new Sandbox();
    private Pipeline pipeline = new Pipeline();
    private Security security = new Security();
    private RateLimit rateLimit = new RateLimit();
    private Subscription subscription = new Subscription();
    private Providers providers = new Providers();

    public Llm getLlm() { return llm; }
    public void setLlm(Llm llm) { this.llm = llm; }

    public Anthropic getAnthropic() { return anthropic; }
    public void setAnthropic(Anthropic anthropic) { this.anthropic = anthropic; }

    public Gemini getGemini() { return gemini; }
    public void setGemini(Gemini gemini) { this.gemini = gemini; }

    public Sandbox getSandbox() { return sandbox; }
    public void setSandbox(Sandbox sandbox) { this.sandbox = sandbox; }

    public Pipeline getPipeline() { return pipeline; }
    public void setPipeline(Pipeline pipeline) { this.pipeline = pipeline; }

    public Security getSecurity() { return security; }
    public void setSecurity(Security security) { this.security = security; }

    public RateLimit getRateLimit() { return rateLimit; }
    public void setRateLimit(RateLimit rateLimit) { this.rateLimit = rateLimit; }

    public Subscription getSubscription() { return subscription; }
    public void setSubscription(Subscription subscription) { this.subscription = subscription; }

    public Providers getProviders() { return providers; }
    public void setProviders(Providers providers) { this.providers = providers; }

    public static class Llm {
        private String provider = "anthropic";

        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
    }

    public static class Gemini {
        private String apiKey = "";
        private String apiUrl = "https://generativelanguage.googleapis.com/v1beta";
        private String model = "gemini-3.5-flash-lite";
        private int maxTokens = 8192;
        private int timeoutSeconds = 60;
        private int maxRetries = 4;
        private long initialBackoffMs = 1500;
        private long maxBackoffMs = 20000;

        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getApiUrl() { return apiUrl; }
        public void setApiUrl(String apiUrl) { this.apiUrl = apiUrl; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public int getMaxTokens() { return maxTokens; }
        public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
        public int getMaxRetries() { return maxRetries; }
        public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }
        public long getInitialBackoffMs() { return initialBackoffMs; }
        public void setInitialBackoffMs(long initialBackoffMs) { this.initialBackoffMs = initialBackoffMs; }
        public long getMaxBackoffMs() { return maxBackoffMs; }
        public void setMaxBackoffMs(long maxBackoffMs) { this.maxBackoffMs = maxBackoffMs; }
    }

    public static class Anthropic {
        private String apiKey = "";
        private String apiUrl = "https://api.anthropic.com/v1/messages";
        private String model = "claude-sonnet-4-20250514";
        private int maxTokens = 4096;
        private int timeoutSeconds = 60;
        private boolean demoMode = false;

        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getApiUrl() { return apiUrl; }
        public void setApiUrl(String apiUrl) { this.apiUrl = apiUrl; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public int getMaxTokens() { return maxTokens; }
        public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
        public boolean isDemoMode() { return demoMode; }
        public void setDemoMode(boolean demoMode) { this.demoMode = demoMode; }
    }

    public static class Sandbox {
        private String url = "";
        private String authToken = "";
        private String rootDir = "/tmp/velqon-sandbox";
        private int commandTimeoutSeconds = 120;

        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public String getAuthToken() { return authToken; }
        public void setAuthToken(String authToken) { this.authToken = authToken; }
        public String getRootDir() { return rootDir; }
        public void setRootDir(String rootDir) { this.rootDir = rootDir; }
        public int getCommandTimeoutSeconds() { return commandTimeoutSeconds; }
        public void setCommandTimeoutSeconds(int commandTimeoutSeconds) { this.commandTimeoutSeconds = commandTimeoutSeconds; }
    }

    public static class Pipeline {
        private int maxDebugRetries = 3;
        private int maxContextChars = 16_000;
        private long estimatedSolutionTokens = 6_000;

        public int getMaxDebugRetries() { return maxDebugRetries; }
        public void setMaxDebugRetries(int maxDebugRetries) { this.maxDebugRetries = maxDebugRetries; }
        public int getMaxContextChars() { return maxContextChars; }
        public void setMaxContextChars(int maxContextChars) { this.maxContextChars = maxContextChars; }
        public long getEstimatedSolutionTokens() { return estimatedSolutionTokens; }
        public void setEstimatedSolutionTokens(long estimatedSolutionTokens) { this.estimatedSolutionTokens = estimatedSolutionTokens; }
    }

    public static class Security {
        private String jwtSecret = "";
        private long jwtExpirationSeconds = 86400;
        private long defaultTokenLimit = 100_000;
        private long dailyTokenLimit = 100_000;
        private String allowedOrigins = "http://localhost:5173,http://127.0.0.1:5173";

        public String getJwtSecret() { return jwtSecret; }
        public void setJwtSecret(String jwtSecret) { this.jwtSecret = jwtSecret; }
        public long getJwtExpirationSeconds() { return jwtExpirationSeconds; }
        public void setJwtExpirationSeconds(long jwtExpirationSeconds) { this.jwtExpirationSeconds = jwtExpirationSeconds; }
        public long getDefaultTokenLimit() { return defaultTokenLimit; }
        public void setDefaultTokenLimit(long defaultTokenLimit) { this.defaultTokenLimit = defaultTokenLimit; }
        public long getDailyTokenLimit() { return dailyTokenLimit; }
        public void setDailyTokenLimit(long dailyTokenLimit) { this.dailyTokenLimit = dailyTokenLimit; }
        public String getAllowedOrigins() { return allowedOrigins; }
        public void setAllowedOrigins(String allowedOrigins) { this.allowedOrigins = allowedOrigins; }
    }

    public static class RateLimit {
        private boolean enabled = true;
        private int authMaxRequests = 10;
        private long authWindowSeconds = 60;
        private int evaluateMaxRequests = 3;
        private long evaluateWindowSeconds = 60;
        private int pipelineMaxRequests = 20;
        private long pipelineWindowSeconds = 60;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getAuthMaxRequests() { return authMaxRequests; }
        public void setAuthMaxRequests(int authMaxRequests) { this.authMaxRequests = authMaxRequests; }
        public long getAuthWindowSeconds() { return authWindowSeconds; }
        public void setAuthWindowSeconds(long authWindowSeconds) { this.authWindowSeconds = authWindowSeconds; }
        public int getEvaluateMaxRequests() { return evaluateMaxRequests; }
        public void setEvaluateMaxRequests(int evaluateMaxRequests) { this.evaluateMaxRequests = evaluateMaxRequests; }
        public long getEvaluateWindowSeconds() { return evaluateWindowSeconds; }
        public void setEvaluateWindowSeconds(long evaluateWindowSeconds) { this.evaluateWindowSeconds = evaluateWindowSeconds; }
        public int getPipelineMaxRequests() { return pipelineMaxRequests; }
        public void setPipelineMaxRequests(int pipelineMaxRequests) { this.pipelineMaxRequests = pipelineMaxRequests; }
        public long getPipelineWindowSeconds() { return pipelineWindowSeconds; }
        public void setPipelineWindowSeconds(long pipelineWindowSeconds) { this.pipelineWindowSeconds = pipelineWindowSeconds; }
    }

    public static class Subscription {
        private int freeDailyLimit = 5;
        private int proDailyLimit = 50;
        private int teamDailyLimit = 200;
        private String timezone = "Asia/Kolkata";
        private String billingProvider = "";
        private String billingSecretKey = "";
        private String billingWebhookSecret = "";
        private int proMonthlyPriceInr = 799;
        private int proAnnualPriceInr = 7990;
        private int teamMonthlyPriceInr = 2499;
        private int teamAnnualPriceInr = 24990;

        public int getFreeDailyLimit() { return freeDailyLimit; }
        public void setFreeDailyLimit(int freeDailyLimit) { this.freeDailyLimit = freeDailyLimit; }
        public int getProDailyLimit() { return proDailyLimit; }
        public void setProDailyLimit(int proDailyLimit) { this.proDailyLimit = proDailyLimit; }
        public int getTeamDailyLimit() { return teamDailyLimit; }
        public void setTeamDailyLimit(int teamDailyLimit) { this.teamDailyLimit = teamDailyLimit; }
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
        public String getBillingProvider() { return billingProvider; }
        public void setBillingProvider(String billingProvider) { this.billingProvider = billingProvider; }
        public String getBillingSecretKey() { return billingSecretKey; }
        public void setBillingSecretKey(String billingSecretKey) { this.billingSecretKey = billingSecretKey; }
        public String getBillingWebhookSecret() { return billingWebhookSecret; }
        public void setBillingWebhookSecret(String billingWebhookSecret) { this.billingWebhookSecret = billingWebhookSecret; }
        public int getProMonthlyPriceInr() { return proMonthlyPriceInr; }
        public void setProMonthlyPriceInr(int proMonthlyPriceInr) { this.proMonthlyPriceInr = proMonthlyPriceInr; }
        public int getProAnnualPriceInr() { return proAnnualPriceInr; }
        public void setProAnnualPriceInr(int proAnnualPriceInr) { this.proAnnualPriceInr = proAnnualPriceInr; }
        public int getTeamMonthlyPriceInr() { return teamMonthlyPriceInr; }
        public void setTeamMonthlyPriceInr(int teamMonthlyPriceInr) { this.teamMonthlyPriceInr = teamMonthlyPriceInr; }
        public int getTeamAnnualPriceInr() { return teamAnnualPriceInr; }
        public void setTeamAnnualPriceInr(int teamAnnualPriceInr) { this.teamAnnualPriceInr = teamAnnualPriceInr; }
    }

    public static class Providers {
        private String openaiApiKey = "";
        private String openaiModel = "gpt-4o-mini";
        private String deepseekApiKey = "";
        private String deepseekModel = "deepseek-chat";
        private String mistralApiKey = "";
        private String mistralModel = "mistral-large-latest";
        private String xaiApiKey = "";
        private String xaiModel = "grok-2-latest";
        private String openrouterApiKey = "";
        private String openrouterModel = "meta-llama/llama-3.3-70b-instruct";

        public String getOpenaiApiKey() { return openaiApiKey; }
        public void setOpenaiApiKey(String openaiApiKey) { this.openaiApiKey = openaiApiKey; }
        public String getOpenaiModel() { return openaiModel; }
        public void setOpenaiModel(String openaiModel) { this.openaiModel = openaiModel; }
        public String getDeepseekApiKey() { return deepseekApiKey; }
        public void setDeepseekApiKey(String deepseekApiKey) { this.deepseekApiKey = deepseekApiKey; }
        public String getDeepseekModel() { return deepseekModel; }
        public void setDeepseekModel(String deepseekModel) { this.deepseekModel = deepseekModel; }
        public String getMistralApiKey() { return mistralApiKey; }
        public void setMistralApiKey(String mistralApiKey) { this.mistralApiKey = mistralApiKey; }
        public String getMistralModel() { return mistralModel; }
        public void setMistralModel(String mistralModel) { this.mistralModel = mistralModel; }
        public String getXaiApiKey() { return xaiApiKey; }
        public void setXaiApiKey(String xaiApiKey) { this.xaiApiKey = xaiApiKey; }
        public String getXaiModel() { return xaiModel; }
        public void setXaiModel(String xaiModel) { this.xaiModel = xaiModel; }
        public String getOpenrouterApiKey() { return openrouterApiKey; }
        public void setOpenrouterApiKey(String openrouterApiKey) { this.openrouterApiKey = openrouterApiKey; }
        public String getOpenrouterModel() { return openrouterModel; }
        public void setOpenrouterModel(String openrouterModel) { this.openrouterModel = openrouterModel; }
    }
}
