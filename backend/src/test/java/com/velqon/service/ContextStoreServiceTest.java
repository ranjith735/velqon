package com.velqon.service;

import com.velqon.config.VelqonProperties;
import com.velqon.model.UserDocument;
import com.velqon.repository.*;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ContextStoreServiceTest {

    private ContextStoreService createService(UserRepository userRepo, Clock clock) {
        VelqonProperties props = new VelqonProperties();
        props.getSecurity().setDailyTokenLimit(10_000L);
        return new ContextStoreService(
                userRepo,
                mock(RequirementRepository.class),
                mock(PlanRepository.class),
                mock(ArtifactRepository.class),
                mock(TestRunRepository.class),
                mock(PromptLogRepository.class),
                mock(DeploymentRepository.class),
                props,
                clock
        );
    }

    @Test
    void dailyIstReset_resetsDailyCounterWhilePreservingLifetimeTokens() {
        UserDocument user = new UserDocument();
        user.setId("u1");
        user.setTokensUsed(150_000L); // lifetime > daily limit
        user.setDailyTokensUsed(9_500L);
        user.setDailyTokenLimit(10_000L);
        user.setTokenBudgetDateIst("2026-12-18");

        UserRepository userRepo = mock(UserRepository.class);
        when(userRepo.findById("u1")).thenReturn(Optional.of(user));
        when(userRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // 2026-12-18T18:35:00Z == 2026-12-19 00:05 IST
        Clock afterIstMidnight = Clock.fixed(Instant.parse("2026-12-18T18:35:00Z"), ZoneOffset.UTC);
        ContextStoreService svc = createService(userRepo, afterIstMidnight);

        assertDoesNotThrow(() -> svc.checkTokenLimit("u1"));
        assertEquals(0L, user.getDailyTokensUsed());
        assertEquals(150_000L, user.getTokensUsed());
        assertEquals("2026-12-19", user.getTokenBudgetDateIst());
    }

    @Test
    void reserveAndReconcile_isConcurrencySafeAndIdempotent() throws Exception {
        UserDocument user = new UserDocument();
        user.setId("u1");
        user.setDailyTokenLimit(10_000L);
        user.setTokenBudgetDateIst("2026-12-19");
        AtomicReference<UserDocument> ref = new AtomicReference<>(user);

        UserRepository userRepo = mock(UserRepository.class);
        when(userRepo.findById("u1")).thenAnswer(inv -> Optional.of(ref.get()));
        when(userRepo.save(any())).thenAnswer(inv -> {
            ref.set(inv.getArgument(0));
            return ref.get();
        });

        Clock fixed = Clock.fixed(Instant.parse("2026-12-19T10:00:00Z"), ZoneOffset.UTC);
        ContextStoreService svc = createService(userRepo, fixed);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch latch = new CountDownLatch(4);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger blocked = new AtomicInteger(0);
        for (int i = 0; i < 4; i++) {
            pool.submit(() -> {
                try {
                    svc.reserveTokens("u1", 4_000L, "fanout");
                    succeeded.incrementAndGet();
                } catch (TokenBudgetExceededException ex) {
                    blocked.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        pool.shutdown();

        assertEquals(2, succeeded.get());
        assertEquals(2, blocked.get());
        assertEquals(8_000L, user.getDailyTokensReserved());

        // Reconcile/release idempotency
        ContextStoreService.TokenReservation res = new ContextStoreService.TokenReservation("r1", "u1", 4_000L);
        svc.reconcileReservation(res, 1_200L);
        svc.reconcileReservation(res, 1_200L); // second call must be a no-op
        assertEquals(4_000L, user.getDailyTokensReserved());
        assertEquals(1_200L, user.getDailyTokensUsed());
        assertEquals(1_200L, user.getTokensUsed());
    }
}
