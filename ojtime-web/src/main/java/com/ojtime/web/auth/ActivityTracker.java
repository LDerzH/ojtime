package com.ojtime.web.auth;

import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户活跃上报（「在线用户」统计改进）。
 *
 * <p>背景：JWT 无状态，站点此前用 {@code users.last_login_at}（最近登录）近似在线，不准。
 * 本类在每次已登录请求时把 {@code users.last_active_at = now()}，从而可按「最近活跃」
 * 精确统计在线人数与名单。</p>
 *
 * <p><b>节流</b>：进程内缓存「上次上报时间戳」，同一用户 {@value #THROTTLE_MS} 毫秒
 * （60 秒）内最多写库一次，避免每请求都 update 造成 DB 压力。</p>
 *
 * <p><b>绝不影响主流程</b>：{@link #touch(Long)} 内部吞掉所有异常（调用方
 * {@link JwtAuthenticationFilter} 也再次 try/catch），任何失败都只记 debug 日志，
 * 不影响正常请求。</p>
 *
 * <p>只依赖 JDK 并发容器 + 既有 UserMapper，不引入新依赖。</p>
 */
@Component
public class ActivityTracker {

    private static final Logger log = LoggerFactory.getLogger(ActivityTracker.class);

    /** 同一用户两次写库的最小间隔（毫秒）：60 秒。 */
    public static final long THROTTLE_MS = 60_000L;

    /** 在线窗口（分钟）：最近 {@value} 分钟内有活跃视为在线。 */
    public static final int ONLINE_WINDOW_MINUTES = 5;

    /** 在线名单返回上限。 */
    public static final int ONLINE_LIST_LIMIT = 500;

    private final UserMapper userMapper;

    /** userId → 上次写库时间戳（毫秒）。 */
    private final ConcurrentHashMap<Long, Long> lastWrite = new ConcurrentHashMap<>();

    public ActivityTracker(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    /**
     * 上报一次活跃（带节流）。任何异常都被吞掉，绝不影响调用方主流程。
     *
     * @param userId 用户 id（null 直接忽略）
     */
    public void touch(Long userId) {
        if (userId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        try {
            Long prev = lastWrite.get(userId);
            if (prev != null && now - prev < THROTTLE_MS) {
                return; // 60 秒内已上报，跳过
            }
            // 先占位再写库，避免并发下同一用户重复写（写失败时下方会移除占位）。
            lastWrite.put(userId, now);
            // 用 MyBatis-Plus updateById 只改 last_active_at（该字段无更新策略问题）。
            int rows = userMapper.touchLastActive(userId, OffsetDateTime.now());
            if (rows <= 0) {
                // 用户不存在（可能已删）→ 清缓存，避免无意义节流
                lastWrite.remove(userId);
            }
        } catch (Exception e) {
            lastWrite.remove(userId);
            log.debug("活跃上报失败 userId={}: {}", userId, e.toString());
        }
    }

    /** 清空节流缓存（测试 / 运维用）。 */
    public void clear() {
        lastWrite.clear();
    }
}
