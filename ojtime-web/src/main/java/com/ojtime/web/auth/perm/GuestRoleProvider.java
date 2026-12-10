package com.ojtime.web.auth.perm;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.role.entity.Role;
import com.ojtime.web.role.mapper.RoleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 游客角色权限提供者（统一 RBAC P3）。
 *
 * <p>游客不是一个可被分配的数据库角色，而是「未登录请求」所使用的虚拟身份。
 * 其权限点来自内置角色 <b>「游客」</b>（{@code builtin=true}，代码层保护不可删除/改名，
 * 但可在后台「角色管理」调整权限点）。</p>
 *
 * <p>为避免每次请求查库，本类做 <b>30 秒 TTL 缓存</b>；角色管理保存时会调用
 * {@link #invalidate()} 立即失效，做到「改完即生效」。</p>
 */
@Component
public class GuestRoleProvider {

    private static final Logger log = LoggerFactory.getLogger(GuestRoleProvider.class);

    /** 内置「游客」角色名（唯一标识）。 */
    public static final String GUEST_ROLE_NAME = "游客";

    private static final long TTL_MS = 30_000L;

    private final RoleMapper roleMapper;
    private final ObjectMapper objectMapper;

    private volatile Set<String> cached;
    private final AtomicLong loadedAt = new AtomicLong(0);

    public GuestRoleProvider(RoleMapper roleMapper, ObjectMapper objectMapper) {
        this.roleMapper = roleMapper;
        this.objectMapper = objectMapper;
    }

    /** 游客权限点集合（DB「游客」角色；查不到则回退代码预设 {@link RolePermissions#guestKeys()}）。 */
    public Set<String> permissions() {
        long now = System.currentTimeMillis();
        Set<String> c = cached;
        if (c != null && now - loadedAt.get() < TTL_MS) {
            return c;
        }
        Set<String> fresh = load();
        cached = fresh;
        loadedAt.set(now);
        return fresh;
    }

    /** 立即失效缓存（角色管理保存后调用）。 */
    public void invalidate() {
        loadedAt.set(0);
        cached = null;
    }

    private Set<String> load() {
        try {
            Role r = roleMapper.selectOne(new LambdaQueryWrapper<Role>()
                    .eq(Role::getName, GUEST_ROLE_NAME)
                    .last("limit 1"));
            if (r == null || r.getPermissions() == null || r.getPermissions().isBlank()) {
                return RolePermissions.guestKeys();
            }
            List<String> list = objectMapper.readValue(r.getPermissions(),
                    new TypeReference<List<String>>() {
                    });
            return Collections.unmodifiableSet(new LinkedHashSet<>(list));
        } catch (Exception e) {
            log.warn("读取游客角色权限失败，回退代码预设: {}", e.toString());
            return RolePermissions.guestKeys();
        }
    }
}
