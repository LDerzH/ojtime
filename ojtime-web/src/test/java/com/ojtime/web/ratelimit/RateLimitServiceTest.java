package com.ojtime.web.ratelimit;

import com.ojtime.web.audit.AuditService;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link RateLimitService} 单测：滑动窗口计数 / 超限 429 / 窗口过期恢复 / 各作用域开关 /
 * 总开关 / 豁免 / 敏感词联动冷却 / 线程安全（并发计数）。
 */
class RateLimitServiceTest {

    private RateLimitSettings settings;
    private UserMapper userMapper;
    private RolePermissionResolver resolver;
    private AuditService auditService;
    private RateLimitService service;

    /** 可变时钟（毫秒）。 */
    private long nowRef = 1_000_000L;

    @BeforeEach
    void setUp() {
        settings = mock(RateLimitSettings.class);
        userMapper = mock(UserMapper.class);
        resolver = mock(RolePermissionResolver.class);
        auditService = mock(AuditService.class);
        service = new RateLimitService(settings, userMapper, resolver, auditService);
        service.setClockForTest(() -> nowRef);
        nowRef = 1_000_000L;
        when(userMapper.selectById(anyLong())).thenReturn(null); // 默认：查无此人 → 不豁免
    }

    // ---------------- 构造工具 ----------------

    private static RateLimitSettings.ScopeCfg s(boolean en, int win, int max) {
        return new RateLimitSettings.ScopeCfg(en, win, max);
    }

    private static Map<String, RateLimitSettings.ScopeCfg> allScopes(int win, int max) {
        Map<String, RateLimitSettings.ScopeCfg> m = new LinkedHashMap<>();
        for (String scope : RateScope.ALL) {
            m.put(scope, s(true, win, max));
        }
        return m;
    }

    private static RateLimitSettings.Cfg cfg(boolean enabled, boolean exempt, boolean onSens,
                                             int dur, Set<String> sensScopes,
                                             Map<String, RateLimitSettings.ScopeCfg> scopes) {
        return new RateLimitSettings.Cfg(enabled, exempt, onSens, dur, sensScopes, scopes);
    }

    private void withCfg(RateLimitSettings.Cfg c) {
        when(settings.load()).thenReturn(c);
    }

    // ---------------- 频率限流 ----------------

    @Test
    void allowsUpToMaxThenBlocks() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 3));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));

        service.check(5L, RateScope.POST);
        service.check(5L, RateScope.POST);
        service.check(5L, RateScope.POST);
        assertThatThrownBy(() -> service.check(5L, RateScope.POST))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("频繁");
        assertThat(service.windowCount(5L, RateScope.POST)).isEqualTo(3);
    }

    @Test
    void scopesAreIndependent() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 2));
        scopes.put(RateScope.PM, s(true, 60, 2));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));

        service.check(5L, RateScope.POST);
        service.check(5L, RateScope.POST);
        assertThatThrownBy(() -> service.check(5L, RateScope.POST))
                .isInstanceOf(TooManyRequestsException.class);
        // pm 不受 post 影响
        service.check(5L, RateScope.PM);
        service.check(5L, RateScope.PM);
        assertThatThrownBy(() -> service.check(5L, RateScope.PM))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void differentUsersIndependent() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 1));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));

        service.check(5L, RateScope.POST);
        assertThatThrownBy(() -> service.check(5L, RateScope.POST))
                .isInstanceOf(TooManyRequestsException.class);
        service.check(6L, RateScope.POST); // 另一用户不受影响
    }

    @Test
    void windowExpiresRecovers() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 2));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));

        service.check(5L, RateScope.POST);
        service.check(5L, RateScope.POST);
        assertThatThrownBy(() -> service.check(5L, RateScope.POST))
                .isInstanceOf(TooManyRequestsException.class);

        nowRef += 61_000L; // 窗口滑过
        service.check(5L, RateScope.POST);
        assertThat(service.windowCount(5L, RateScope.POST)).isEqualTo(1);
    }

    @Test
    void scopeDisabledDoesNotLimit() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(false, 60, 1));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));

        for (int i = 0; i < 50; i++) {
            service.check(5L, RateScope.POST);
        }
    }

    @Test
    void globalDisabledDoesNotLimit() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 1));
        withCfg(cfg(false, true, false, 10, Set.of(), scopes));

        for (int i = 0; i < 50; i++) {
            service.check(5L, RateScope.POST);
        }
    }

    @Test
    void nullUidPassesThrough() {
        withCfg(cfg(true, true, false, 10, Set.of(), allScopes(60, 1)));
        service.check(null, RateScope.POST);
    }

    // ---------------- 豁免 ----------------

    @Test
    void ownerIsExempt() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 1));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));
        // 阶段194：豁免判定从 isOwner 扩展为 isProtected（owner + system）
        when(resolver.isProtected(5L)).thenReturn(true);

        for (int i = 0; i < 50; i++) {
            service.check(5L, RateScope.POST);
        }
    }

    @Test
    void teacherIsExempt() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 1));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));
        when(userMapper.selectById(5L)).thenReturn(new User());
        when(resolver.effectivePermissions(5L, null)).thenReturn(Set.of(PermKeys.IDENTITY_TEACHER));

        for (int i = 0; i < 50; i++) {
            service.check(5L, RateScope.POST);
        }
    }

    @Test
    void exemptStaffOffAppliesLimit() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 60, 1));
        withCfg(cfg(true, false, false, 10, Set.of(), scopes)); // exemptStaff=false
        when(userMapper.selectById(5L)).thenReturn(new User());
        when(resolver.effectivePermissions(5L, null)).thenReturn(Set.of(PermKeys.IDENTITY_TEACHER));

        service.check(5L, RateScope.POST);
        assertThatThrownBy(() -> service.check(5L, RateScope.POST))
                .isInstanceOf(TooManyRequestsException.class);
    }

    // ---------------- 敏感词联动 ----------------

    @Test
    void sensitiveHitBlocksScopedOperations() {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 100);
        withCfg(cfg(true, true, true, 10, Set.of(RateScope.POST, RateScope.PM), scopes));

        service.applySensitive(5L);

        assertThatThrownBy(() -> service.check(5L, RateScope.POST))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("敏感词");
        assertThatThrownBy(() -> service.check(5L, RateScope.PM))
                .isInstanceOf(TooManyRequestsException.class);
        // 不在联动作用域内的操作照常
        service.check(5L, RateScope.RECORD);
        verify(auditService).record(any(AuditLog.class));
    }

    @Test
    void sensitiveCooldownExpires() {
        withCfg(cfg(true, true, true, 10, Set.of(RateScope.POST, RateScope.PM), allScopes(60, 100)));
        service.applySensitive(5L);
        assertThatThrownBy(() -> service.check(5L, RateScope.POST))
                .isInstanceOf(TooManyRequestsException.class);

        nowRef += 11 * 60_000L; // 超过 10 分钟
        service.check(5L, RateScope.POST);
    }

    @Test
    void onSensitiveDisabledNoCooldown() {
        withCfg(cfg(true, true, false, 10, Set.of(RateScope.POST), allScopes(60, 100)));
        service.applySensitive(5L);
        service.check(5L, RateScope.POST); // 不受限
    }

    @Test
    void sensitiveExemptUserNotLimited() {
        withCfg(cfg(true, true, true, 10, Set.of(RateScope.POST), allScopes(60, 100)));
        // 阶段194：豁免判定从 isOwner 扩展为 isProtected（owner + system）
        when(resolver.isProtected(5L)).thenReturn(true);
        service.applySensitive(5L);
        service.check(5L, RateScope.POST); // protected 用户豁免
    }

    @Test
    void sweepClearsExpiredCooldownAndWindows() {
        withCfg(cfg(true, true, true, 10, Set.of(RateScope.POST), allScopes(60, 100)));
        service.applySensitive(5L);
        service.check(5L, RateScope.RECORD); // 非联动作用域，仅登记窗口
        assertThat(service.stats().getSensitiveLimitedUsers()).isEqualTo(1);

        nowRef += 3_601_000L; // 1h+，冷却与窗口键都过期
        service.sweep();
        assertThat(service.stats().getSensitiveLimitedUsers()).isZero();
        assertThat(service.stats().getWindowKeys()).isZero();
    }

    // ---------------- 线程安全 ----------------

    @Test
    void concurrentChecksRespectMax() throws Exception {
        Map<String, RateLimitSettings.ScopeCfg> scopes = allScopes(60, 10);
        scopes.put(RateScope.POST, s(true, 300, 10));
        withCfg(cfg(true, true, false, 10, Set.of(), scopes));

        int threads = 60;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger passed = new AtomicInteger();
        AtomicInteger blocked = new AtomicInteger();
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    service.check(5L, RateScope.POST);
                    passed.incrementAndGet();
                } catch (TooManyRequestsException e) {
                    blocked.incrementAndGet();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(passed.get()).isEqualTo(10);
        assertThat(blocked.get()).isEqualTo(threads - 10);
        assertThat(service.windowCount(5L, RateScope.POST)).isEqualTo(10);
    }
}
