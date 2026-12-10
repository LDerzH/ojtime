package com.ojtime.web.ratelimit;

import com.ojtime.web.audit.AuditService;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.message.mute.MuteService;
import com.ojtime.web.ratelimit.dto.RateLimitStatsVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * 限流核心服务（阶段 142「限流联动」）。
 *
 * <p>两块能力：</p>
 * <ol>
 *   <li><b>A · 敏感词命中联动限流</b>：命中敏感词后对该用户施加一段冷却时长
 *       （{@link #applySensitive(Long)}），冷却期内四类（可配）操作一律 429。</li>
 *   <li><b>B · 纯频率限流</b>：按作用域做「窗口内最多 N 次」（{@link #check(Long, String)}）。</li>
 * </ol>
 *
 * <p><b>存储</b>：单实例部署，纯内存（{@link ConcurrentHashMap} + 时间戳队列 / 冷却截止时间），
 * 不上 Redis。定期清理过期条目防内存泄漏（daemon 线程，5 分钟一次）。</p>
 *
 * <p><b>失败模式</b>：<b>fail-open</b> —— 限流器内部任何异常都放行，绝不因限流故障阻断正常业务。</p>
 *
 * <p><b>豁免</b>：站点所有者 / admin（持 {@code mute.apply} 视为管理档）/ 持
 * {@code identity.teacher|admin} 者默认豁免（受 {@code rate.exemptStaff} 开关控制），与敏感词
 * {@code exemptStaff} 口径一致。</p>
 */
@Service
public class RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);

    /** 频率窗口 key 分隔符。 */
    private static final char KEY_SEP = '|';

    /** 后台清理间隔（秒）。 */
    private static final long SWEEP_INTERVAL_SECONDS = 300;

    private final RateLimitSettings settings;
    private final UserMapper userMapper;
    private final RolePermissionResolver permissionResolver;
    private final AuditService auditService;

    /** 频率窗口：key = scope|uid → 命中时间戳队列（毫秒，升序）。 */
    private final ConcurrentHashMap<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    /** 敏感词命中冷却：uid → 冷却截止时间（毫秒）。 */
    private final ConcurrentHashMap<Long, Long> sensitiveUntil = new ConcurrentHashMap<>();

    /** 可注入时钟（便于单测控制时间）。 */
    private volatile LongSupplier clock = System::currentTimeMillis;

    private ScheduledExecutorService sweeper;

    public RateLimitService(RateLimitSettings settings,
                            UserMapper userMapper,
                            RolePermissionResolver permissionResolver,
                            AuditService auditService) {
        this.settings = settings;
        this.userMapper = userMapper;
        this.permissionResolver = permissionResolver;
        this.auditService = auditService;
    }

    @PostConstruct
    void startSweeper() {
        sweeper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "rate-limit-sweeper");
            t.setDaemon(true);
            return t;
        });
        sweeper.scheduleWithFixedDelay(this::sweep,
                SWEEP_INTERVAL_SECONDS, SWEEP_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stopSweeper() {
        if (sweeper != null) {
            sweeper.shutdownNow();
        }
    }

    /** 单测注入时钟。 */
    void setClockForTest(LongSupplier c) {
        if (c != null) {
            this.clock = c;
        }
    }

    private long now() {
        return clock.getAsLong();
    }

    // ==================================================================
    // B · 频率限流闸门
    // ==================================================================

    /**
     * 操作入口闸门：命中「敏感冷却」或「频率超限」→ 抛 {@link TooManyRequestsException}（429）；
     * 否则登记本次操作并发放行。任何内部异常一律放行。
     *
     * @param uid   操作者 users.id（可空 → 放行）
     * @param scope 作用域（见 {@link RateScope}）
     */
    public void check(Long uid, String scope) {
        try {
            if (uid == null || scope == null) {
                return;
            }
            RateLimitSettings.Cfg cfg = settings.load();
            if (!cfg.enabled()) {
                return;
            }
            if (isExempt(uid, cfg)) {
                return;
            }
            long now = now();

            // A · 敏感词命中冷却
            if (cfg.onSensitiveEnabled()) {
                Long until = sensitiveUntil.get(uid);
                if (until != null) {
                    if (now < until) {
                        if (cfg.onSensitiveScopes().contains(scope)) {
                            throw new TooManyRequestsException(
                                    "因触发敏感词，操作受限，请 " + remainSeconds(until - now) + " 秒后再试");
                        }
                    } else if (sensitiveUntil.remove(uid, until)) {
                        // 过期清理（CAS 防误删并发续期）
                    }
                }
            }

            // B · 纯频率限流
            RateLimitSettings.ScopeCfg sc = cfg.forScope(scope);
            if (sc == null || !sc.enabled()) {
                return;
            }
            long windowMs = sc.windowSeconds() * 1000L;
            String key = scope + KEY_SEP + uid;
            Deque<Long> q = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
            synchronized (q) {
                while (!q.isEmpty() && now - q.peekFirst() >= windowMs) {
                    q.pollFirst();
                }
                if (q.size() >= sc.max()) {
                    long oldest = q.peekFirst();
                    throw new TooManyRequestsException(
                            "操作过于频繁，请 " + remainSeconds(oldest + windowMs - now) + " 秒后再试");
                }
                q.addLast(now);
            }
        } catch (TooManyRequestsException e) {
            throw e;
        } catch (Exception e) {
            log.warn("限流检查异常（放行）: uid={} scope={} err={}", uid, scope, e.toString());
        }
    }

    /**
     * 尝试登记一次操作。<b>仅供内部判定 / 单测</b>：返回 true=放行，false=超限。
     *
     * <p>语义与 {@link #check(Long, String)} 的「频率部分」一致，但不抛异常、不校验冷却。</p>
     */
    public boolean tryAcquire(Long uid, String scope, int windowSeconds, int max, long nowMillis) {
        if (uid == null || scope == null || max <= 0 || windowSeconds <= 0) {
            return true;
        }
        String key = scope + KEY_SEP + uid;
        Deque<Long> q = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        long windowMs = windowSeconds * 1000L;
        synchronized (q) {
            while (!q.isEmpty() && nowMillis - q.peekFirst() >= windowMs) {
                q.pollFirst();
            }
            if (q.size() >= max) {
                return false;
            }
            q.addLast(nowMillis);
            return true;
        }
    }

    // ==================================================================
    // A · 敏感词命中联动限流
    // ==================================================================

    /**
     * 敏感词命中后施加冷却限流（best-effort，绝不抛异常）。
     *
     * <p>已达 / 未达禁言阈值均会调用（由调用方在存在 level≥2 命中时触发）。</p>
     */
    public void applySensitive(Long uid) {
        try {
            if (uid == null) {
                return;
            }
            RateLimitSettings.Cfg cfg = settings.load();
            if (!cfg.enabled() || !cfg.onSensitiveEnabled()) {
                return;
            }
            if (isExempt(uid, cfg)) {
                return;
            }
            Set<String> scopes = cfg.onSensitiveScopes();
            if (scopes.isEmpty()) {
                return;
            }
            long until = now() + cfg.onSensitiveDurationMinutes() * 60_000L;
            sensitiveUntil.merge(uid, until, Math::max);
            log.info("敏感词命中触发限流: uid={} durationMinutes={} scopes={}",
                    uid, cfg.onSensitiveDurationMinutes(), scopes);
            writeAudit(uid, cfg, scopes);
        } catch (Exception e) {
            log.warn("敏感词联动限流失败（不影响主流程）: uid={} err={}", uid, e.toString());
        }
    }

    /** 当前是否处于敏感词冷却（供管理端查看）。 */
    public boolean isSensitiveLimited(Long uid) {
        if (uid == null) {
            return false;
        }
        Long until = sensitiveUntil.get(uid);
        return until != null && now() < until;
    }

    /**
     * 解除某用户的敏感词冷却（管理端手动放行）。
     *
     * @return 解除前剩余秒数；0 表示本来就不在冷却中
     */
    public long clearSensitive(Long uid) {
        if (uid == null) {
            return 0;
        }
        Long until = sensitiveUntil.remove(uid);
        if (until == null) {
            return 0;
        }
        long remain = until - now();
        long sec = remain > 0 ? remain / 1000 : 0;
        log.info("管理员解除敏感词冷却: uid={} 剩余{}秒", uid, sec);
        return sec;
    }

    /** 解除全部用户的敏感词冷却，返回解除人数。 */
    public int clearAllSensitive() {
        int n = sensitiveUntil.size();
        sensitiveUntil.clear();
        log.info("管理员清空全部敏感词冷却: {}人", n);
        return n;
    }

    /** 当前处于冷却中的用户列表（uid → 剩余秒数）。 */
    public java.util.Map<Long, Long> listSensitive() {
        long now = now();
        java.util.Map<Long, Long> out = new java.util.LinkedHashMap<>();
        sensitiveUntil.forEach((uid, until) -> {
            long remain = until - now;
            if (remain > 0) {
                out.put(uid, remain / 1000);
            }
        });
        return out;
    }

    /** 管理端统计：当前处于敏感冷却的用户数 + 各作用域窗口条目数。 */
    public RateLimitStatsVO stats() {
        long now = now();
        int limited = 0;
        for (Map.Entry<Long, Long> e : sensitiveUntil.entrySet()) {
            Long v = e.getValue();
            if (v != null && v > now) {
                limited++;
            }
        }
        RateLimitStatsVO vo = new RateLimitStatsVO();
        vo.setSensitiveLimitedUsers(limited);
        vo.setWindowKeys(windows.size());
        vo.setRunning(true);
        return vo;
    }

    private void writeAudit(Long uid, RateLimitSettings.Cfg cfg, Set<String> scopes) {
        try {
            AuditLog a = new AuditLog();
            a.setActorId(null);
            a.setActorName("system");
            a.setAction("rate.sensitive.limit");
            a.setTargetType("user");
            a.setTargetId(String.valueOf(uid));
            a.setSuccess(true);
            a.setCreatedAt(OffsetDateTime.now());
            a.setDetail("{\"source\":\"sensitive\",\"durationMinutes\":" + cfg.onSensitiveDurationMinutes()
                    + ",\"scopes\":\"" + String.join(",", scopes) + "\"}");
            auditService.record(a);
        } catch (Exception e) {
            log.warn("敏感词联动限流审计写入失败: {}", e.toString());
        }
    }

    // ==================================================================
    // 清理
    // ==================================================================

    /** 清理过期条目（定期执行 + 供单测直接调用）。 */
    public void sweep() {
        try {
            long now = now();
            for (Map.Entry<Long, Long> e : sensitiveUntil.entrySet()) {
                Long v = e.getValue();
                if (v == null || v <= now) {
                    sensitiveUntil.remove(e.getKey(), v);
                }
            }
            // 频率窗口：无配置无法判定窗口长度，保守清理「1 小时无活动」的键
            long idleCutoff = now - 3_600_000L;
            for (Map.Entry<String, Deque<Long>> e : windows.entrySet()) {
                Deque<Long> q = e.getValue();
                synchronized (q) {
                    Long last = q.peekLast();
                    if (last == null || last < idleCutoff) {
                        windows.remove(e.getKey(), q);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("限流清理异常: {}", e.toString());
        }
    }

    // ==================================================================
    // 豁免
    // ==================================================================

    /** 用户豁免判定（owner / admin / 教师，受 {@code rate.exemptStaff} 控制）。 */
    private boolean isExempt(Long uid, RateLimitSettings.Cfg cfg) {
        if (uid == null) {
            return false;
        }
        if (uid == MuteService.SYSTEM_USER_ID) {
            return true;
        }
        if (!cfg.exemptStaff()) {
            return false;
        }
        try {
            if (permissionResolver.isProtected(uid)) {
                return true;
            }
            User u = userMapper.selectById(uid);
            if (u == null) {
                return false;
            }
            Set<String> perms = permissionResolver.effectivePermissions(uid, u.getPermission());
            return perms != null && (perms.contains(PermKeys.IDENTITY_TEACHER)
                    || perms.contains(PermKeys.IDENTITY_ADMIN)
                    || perms.contains(PermKeys.MUTE_APPLY)); // 管理档
        } catch (Exception e) {
            log.debug("限流豁免判定失败（按不豁免处理）: uid={}, err={}", uid, e.toString());
            return false;
        }
    }

    /** 剩余秒数（向上取整，至少 1）。 */
    private static long remainSeconds(long remainMs) {
        return Math.max(1, (remainMs + 999) / 1000);
    }

    /** 当前登记的操作数（供单测 / 观测）。 */
    long windowCount(Long uid, String scope) {
        Deque<Long> q = windows.get(scope + KEY_SEP + uid);
        if (q == null) {
            return 0;
        }
        synchronized (q) {
            return q.size();
        }
    }
}
