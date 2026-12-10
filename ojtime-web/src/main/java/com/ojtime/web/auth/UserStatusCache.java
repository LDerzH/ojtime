package com.ojtime.web.auth;

import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 账号启用状态短缓存（阶段41：禁用用户后立即踢下线）。
 *
 * <p>背景：JWT 是无状态的，登录时把 {@code status} 快照写进 claims。用户登录后被禁用，
 * 手里的 token 仍然有效。{@link JwtAuthenticationFilter} 现在每次请求都会确认账号<b>当前</b>
 * 是否为启用态，本类为该确认提供一个进程内短缓存，避免每请求查库。</p>
 *
 * <p><b>策略</b>：</p>
 * <ul>
 *   <li>缓存键 = {@code userId}，值 = {@code (found, status, 过期时间戳)}；</li>
 *   <li>TTL = {@value #TTL_MS} 毫秒（60 秒）：<b>禁用 / 解禁后最多 60 秒生效</b>；</li>
 *   <li>命中且未过期 → 直接用缓存；未命中 / 已过期 → 查库并回填；</li>
 *   <li>管理员在 {@code AdminUserService.update} 改状态时调用 {@link #evict(Long)} <b>主动失效</b>，
 *       使禁用 / 解禁<b>立即生效</b>（无需等 TTL）。</li>
 * </ul>
 *
 * <p><b>边界</b>：查不到用户（{@code found=false}）视为「不存在 / 已删」→ 由过滤器<b>拒绝</b>并记日志；
 * 不做 Owner 特殊放行，以免掩盖数据异常。DB 查询异常会向上抛，被过滤器既有 catch 捕获 →
 * 当作无效 token 处理（fail-closed）。</p>
 *
 * <p>实现只用 JDK 自带并发容器（{@link ConcurrentHashMap}），不引入 Caffeine / Guava。</p>
 */
@Component
public class UserStatusCache {

    /** 缓存有效期（毫秒）：60 秒。 */
    public static final long TTL_MS = 60_000L;

    private final UserMapper userMapper;
    private final ConcurrentHashMap<Long, Entry> cache = new ConcurrentHashMap<>();

    public UserStatusCache(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    /**
     * 解析某用户的启用状态（带缓存）。
     *
     * @param userId 用户 id（可为 null → 直接判定为「不存在」）
     * @return 永不为 null 的 {@link Status}
     */
    public Status resolve(Long userId) {
        if (userId == null) {
            return Status.notFound();
        }
        long now = System.currentTimeMillis();
        Entry e = cache.get(userId);
        if (e != null && e.expireAt() > now) {
            return new Status(e.found(), e.status());
        }
        User u = userMapper.selectStatusById(userId);
        boolean found = u != null;
        int status = found ? (u.getStatus() == null ? 0 : u.getStatus()) : -1;
        cache.put(userId, new Entry(found, status, now + TTL_MS));
        return new Status(found, status);
    }

    /**
     * 主动失效某用户缓存（管理员改状态后调用 → 立即生效）。
     */
    public void evict(Long userId) {
        if (userId != null) {
            cache.remove(userId);
        }
    }

    /** 清空全部缓存（测试 / 运维用）。 */
    public void clear() {
        cache.clear();
    }

    /** 单条缓存项。 */
    private record Entry(boolean found, int status, long expireAt) {
    }

    /**
     * 用户状态解析结果。
     *
     * @param found  用户是否存在（false = 不存在 / 已删）
     * @param status 数据库中的 status（found=false 时为 -1，无意义）
     */
    public record Status(boolean found, int status) {

        /** 是否「存在且启用」（status == 0）。 */
        public boolean enabled() {
            return found && status == 0;
        }

        public static Status notFound() {
            return new Status(false, -1);
        }
    }
}
