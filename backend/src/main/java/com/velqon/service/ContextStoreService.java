package com.velqon.service;

import com.velqon.config.VelqonProperties;
import com.velqon.llm.LlmClient;
import com.velqon.model.*;
import com.velqon.repository.*;
import com.velqon.sandbox.SandboxRunner;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ContextStoreService {

    private final UserRepository userRepository;
    private final RequirementRepository requirementRepository;
    private final PlanRepository planRepository;
    private final ArtifactRepository artifactRepository;
    private final TestRunRepository testRunRepository;
    private final PromptLogRepository promptLogRepository;
    private final DeploymentRepository deploymentRepository;
    private final VelqonProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, Object> userLocks = new ConcurrentHashMap<>();

    public ContextStoreService(
            UserRepository userRepository,
            RequirementRepository requirementRepository,
            PlanRepository planRepository,
            ArtifactRepository artifactRepository,
            TestRunRepository testRunRepository,
            PromptLogRepository promptLogRepository,
            DeploymentRepository deploymentRepository
    ) {
        this(userRepository, requirementRepository, planRepository, artifactRepository,
                testRunRepository, promptLogRepository, deploymentRepository, null, Clock.systemUTC());
    }

    @Autowired
    public ContextStoreService(
            UserRepository userRepository,
            RequirementRepository requirementRepository,
            PlanRepository planRepository,
            ArtifactRepository artifactRepository,
            TestRunRepository testRunRepository,
            PromptLogRepository promptLogRepository,
            DeploymentRepository deploymentRepository,
            VelqonProperties properties
    ) {
        this(userRepository, requirementRepository, planRepository, artifactRepository,
                testRunRepository, promptLogRepository, deploymentRepository, properties, Clock.systemUTC());
    }

    public ContextStoreService(
            UserRepository userRepository,
            RequirementRepository requirementRepository,
            PlanRepository planRepository,
            ArtifactRepository artifactRepository,
            TestRunRepository testRunRepository,
            PromptLogRepository promptLogRepository,
            DeploymentRepository deploymentRepository,
            VelqonProperties properties,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.requirementRepository = requirementRepository;
        this.planRepository = planRepository;
        this.artifactRepository = artifactRepository;
        this.testRunRepository = testRunRepository;
        this.promptLogRepository = promptLogRepository;
        this.deploymentRepository = deploymentRepository;
        this.properties = properties;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public UserDocument ensureDefaultUser(String username) {
        String safeName = (username == null || username.isBlank()) ? "default-student" : username.trim();
        return userRepository.findByUsername(safeName).orElseGet(() -> {
            UserDocument user = new UserDocument();
            user.setUsername(safeName);
            user.setEmail(safeName + "@velqon.local");
            return userRepository.save(user);
        });
    }

    public java.util.Optional<UserDocument> findUserByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    public void checkTokenLimit(String userId) {
        checkTokenBudgetAvailable(userId, 1L);
    }

    public void checkTokenBudgetAvailable(String userId, long requiredTokens) {
        if (userId == null) {
            return;
        }
        long needed = Math.max(0L, requiredTokens);
        synchronized (lockFor(userId)) {
            userRepository.findById(userId).ifPresent(user -> {
                boolean changed = normalizeDailyTokenBudget(user);
                if (changed) {
                    userRepository.save(user);
                }
                long limit = resolveDailyTokenLimit(user);
                if (user.getDailyTokensUsed() + user.getDailyTokensReserved() + needed > limit) {
                    throw new TokenBudgetExceededException(
                            user.getDailyTokensUsed(),
                            user.getDailyTokensReserved(),
                            limit,
                            needed,
                            nextIstResetIso(),
                            "at 00:00 IST"
                    );
                }
            });
        }
    }

    public TokenReservation reserveTokens(String userId, long estimatedTokens, String reason) {
        long requested = Math.max(0L, estimatedTokens);
        if (userId == null || requested == 0L) {
            return new TokenReservation(UUID.randomUUID().toString(), userId, 0L);
        }
        synchronized (lockFor(userId)) {
            UserDocument user = userRepository.findById(userId).orElse(null);
            if (user == null) {
                return new TokenReservation(UUID.randomUUID().toString(), userId, 0L);
            }
            normalizeDailyTokenBudget(user);
            long limit = resolveDailyTokenLimit(user);
            long projected = user.getDailyTokensUsed() + user.getDailyTokensReserved() + requested;
            if (projected > limit) {
                userRepository.save(user);
                throw new TokenBudgetExceededException(
                        user.getDailyTokensUsed(),
                        user.getDailyTokensReserved(),
                        limit,
                        requested,
                        nextIstResetIso(),
                        "at 00:00 IST"
                );
            }
            user.setDailyTokensReserved(user.getDailyTokensReserved() + requested);
            userRepository.save(user);
            return new TokenReservation(UUID.randomUUID().toString(), userId, requested);
        }
    }

    public void reconcileReservation(TokenReservation reservation, long actualTokensUsed) {
        if (reservation == null || !reservation.markSettled()) {
            return;
        }
        String userId = reservation.userId();
        if (userId == null) {
            return;
        }
        long actual = Math.max(0L, actualTokensUsed);
        synchronized (lockFor(userId)) {
            userRepository.findById(userId).ifPresent(user -> {
                normalizeDailyTokenBudget(user);
                long remainingReserved = Math.max(0L, user.getDailyTokensReserved() - reservation.reservedTokens());
                user.setDailyTokensReserved(remainingReserved);
                if (actual > 0L) {
                    user.setDailyTokensUsed(user.getDailyTokensUsed() + actual);
                    user.setTokensUsed(user.getTokensUsed() + actual);
                }
                userRepository.save(user);
            });
        }
    }

    public void releaseReservation(TokenReservation reservation) {
        reconcileReservation(reservation, 0L);
    }

    public void recordTokenUsage(String userId, int inputTokens, int outputTokens) {
        if (userId == null) {
            return;
        }
        int total = Math.max(0, inputTokens) + Math.max(0, outputTokens);
        if (total == 0) {
            return;
        }
        synchronized (lockFor(userId)) {
            userRepository.findById(userId).ifPresent(user -> {
                normalizeDailyTokenBudget(user);
                user.setDailyTokensUsed(user.getDailyTokensUsed() + total);
                user.setTokensUsed(user.getTokensUsed() + total);
                userRepository.save(user);
            });
        }
    }

    public DailyTokenBudgetStatus getDailyTokenBudgetStatus(UserDocument user) {
        if (user == null) {
            return new DailyTokenBudgetStatus(0L, 0L, 100_000L, 0L, currentIstDate().toString(), nextIstResetIso());
        }
        synchronized (lockFor(user.getId() == null ? "anon" : user.getId())) {
            boolean changed = normalizeDailyTokenBudget(user);
            if (changed && user.getId() != null) {
                userRepository.save(user);
            }
            long limit = resolveDailyTokenLimit(user);
            return new DailyTokenBudgetStatus(
                    user.getDailyTokensUsed(),
                    user.getDailyTokensReserved(),
                    limit,
                    user.getTokensUsed(),
                    user.getTokenBudgetDateIst(),
                    nextIstResetIso()
            );
        }
    }

    boolean normalizeDailyTokenBudget(UserDocument user) {
        String todayIst = currentIstDate().toString();
        if (!todayIst.equals(user.getTokenBudgetDateIst())) {
            user.setTokenBudgetDateIst(todayIst);
            user.setDailyTokensUsed(0L);
            user.setDailyTokensReserved(0L);
            return true;
        }
        return false;
    }

    private long resolveDailyTokenLimit(UserDocument user) {
        long userLimit = user.getDailyTokenLimit() > 0 ? user.getDailyTokenLimit() : user.getTokenLimit();
        if (userLimit > 0) {
            return userLimit;
        }
        if (properties != null && properties.getSecurity().getDailyTokenLimit() > 0) {
            return properties.getSecurity().getDailyTokenLimit();
        }
        return 100_000L;
    }

    private ZoneId istZone() {
        String tz = properties != null && properties.getSubscription() != null
                ? properties.getSubscription().getTimezone()
                : "Asia/Kolkata";
        return ZoneId.of((tz == null || tz.isBlank()) ? "Asia/Kolkata" : tz);
    }

    private LocalDate currentIstDate() {
        return ZonedDateTime.ofInstant(Instant.now(clock), istZone()).toLocalDate();
    }

    private String nextIstResetIso() {
        LocalDate tomorrow = currentIstDate().plusDays(1);
        return tomorrow.atStartOfDay(istZone()).toInstant().toString();
    }

    private Object lockFor(String userId) {
        return userLocks.computeIfAbsent(userId, k -> new Object());
    }

    public record DailyTokenBudgetStatus(
            long dailyTokensUsed,
            long dailyTokensReserved,
            long dailyTokenLimit,
            long lifetimeTokensUsed,
            String budgetDateIst,
            String nextResetAt
    ) {}

    public static final class TokenReservation {
        private final String reservationId;
        private final String userId;
        private final long reservedTokens;
        private final AtomicBoolean settled = new AtomicBoolean(false);

        public TokenReservation(String reservationId, String userId, long reservedTokens) {
            this.reservationId = reservationId;
            this.userId = userId;
            this.reservedTokens = reservedTokens;
        }

        public String reservationId() { return reservationId; }
        public String userId() { return userId; }
        public long reservedTokens() { return reservedTokens; }
        public boolean markSettled() { return settled.compareAndSet(false, true); }
    }

    public void saveRequirement(String projectId, String text) {
        RequirementDocument doc = new RequirementDocument();
        doc.setProjectId(projectId);
        doc.setText(text);
        requirementRepository.save(doc);
    }

    public void savePlan(String projectId, String analysisJson, String planJson) {
        PlanDocument doc = new PlanDocument();
        doc.setProjectId(projectId);
        doc.setAnalysisJson(analysisJson);
        doc.setPlanJson(planJson);
        planRepository.save(doc);
    }

    public void saveArtifacts(String projectId, String phase, String testCommand, List<GeneratedFile> files, String docs) {
        ArtifactDocument doc = new ArtifactDocument();
        doc.setProjectId(projectId);
        doc.setPhase(phase);
        doc.setTestCommand(testCommand);
        doc.setFiles(files);
        doc.setDocumentationMarkdown(docs);
        artifactRepository.save(doc);
    }

    public void saveTestRun(String projectId, int attempt, String command, SandboxRunner.RunResult result) {
        TestRunDocument doc = new TestRunDocument();
        doc.setProjectId(projectId);
        doc.setAttempt(attempt);
        doc.setCommand(command);
        doc.setPassed(result.passed());
        doc.setExitCode(result.exitCode());
        doc.setDurationMs(result.durationMs());
        doc.setOutput(result.output());
        testRunRepository.save(doc);
    }

    public void savePromptLog(String projectId, String phase, String prompt, LlmClient.LlmResponse response) {
        PromptLogDocument doc = new PromptLogDocument();
        doc.setProjectId(projectId);
        doc.setPhase(phase);
        doc.setPrompt(prompt);
        doc.setResponse(response.text());
        doc.setInputTokens(response.inputTokens());
        doc.setOutputTokens(response.outputTokens());
        doc.setLatencyMs(response.latencyMs());
        promptLogRepository.save(doc);
    }

    public void saveDeployment(String projectId, boolean approved, String summary) {
        DeploymentDocument doc = new DeploymentDocument();
        doc.setProjectId(projectId);
        doc.setApproved(approved);
        doc.setSummary(summary);
        deploymentRepository.save(doc);
    }

    public List<PromptLogDocument> getPromptLogs(String projectId) {
        return promptLogRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
    }
}
