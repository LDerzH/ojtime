package com.ojtime.web.auth.perm;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.role.RoleService;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 「真实姓名」按可见性规则裁剪工具（阶段55「身份标识」）。
 *
 * <p><b>可见性规则（2026-09-23 站长定稿）</b>：</p>
 * <ul>
 *   <li>看<b>自己</b> → 始终返回真名；</li>
 *   <li>看<b>他人</b> → 满足下列任一即返回真名：
 *     <ul>
 *       <li>查看者是教师/管理员（持 {@code identity.teacher}/{@code identity.admin}）；</li>
 *       <li><b>被查看者</b>是教师/管理员（老师的真名始终对学生可见）。</li>
 *     </ul>
 *   </li>
 *   <li>否则返回 {@code null}（置空，前端自然回退到 {@code username}）。</li>
 * </ul>
 *
 * <p><b>统一入口</b>：所有对外返回他人姓名的 VO 组装处都调用本类。</p>
 *
 * <p><b>排除管理类接口</b>：{@code /api/admin/**}（名册、实名审核等）本就要求 staff 权限点，
 * 保持返回真名，不得调用本类裁剪。</p>
 */
@Component
public class RealnameMasker {

    private final RoleService roleService;

    /** 单请求内缓存「教师/管理员」用户 id 集合，避免同一请求多次查库。 */
    private static final ThreadLocal<Set<Long>> REQ_STAFF_CACHE = new ThreadLocal<>();

    public RealnameMasker(RoleService roleService) {
        this.roleService = roleService;
    }

    /** 查看者能否看到目标用户的真实姓名。 */
    public boolean canSee(CurrentUser viewer, Long targetUserId) {
        if (viewer == null) {
            return false;
        }
        // 看自己：始终显示真名
        if (targetUserId != null && targetUserId.equals(viewer.id())) {
            return true;
        }
        // 查看者是教师/管理员
        if (RolePermissions.canSeeRealname(viewer.permissions())) {
            return true;
        }
        // 被查看者是教师/管理员（老师真名始终显示）
        return targetUserId != null && staffUserIds().contains(targetUserId);
    }

    /** 按可见性规则裁剪真名：可见 → 原值；否则 null。 */
    public String mask(String realname, Long targetUserId, CurrentUser viewer) {
        return canSee(viewer, targetUserId) ? realname : null;
    }

    /** 便捷重载：查看者取当前登录用户（可能为 null=匿名）。 */
    public String mask(String realname, Long targetUserId) {
        return mask(realname, targetUserId, AuthUtils.currentUser());
    }

    /**
     * 生成「展示名」：可见真名且真名非空 → 真名；否则回退用户名。
     *
     * <p>等价于 {@code canSee(viewer, targetUserId) ? (realname 非空 ? realname : username) : username}。</p>
     *
     * <p>用于讨论 / 题解等以「展示名」为语义的字段（如 authorName / parentAuthorName）：
     * 前端直接展示该值，不区分真名与用户名。</p>
     */
    public String displayName(String username, String realname, Long targetUserId, CurrentUser viewer) {
        if (canSee(viewer, targetUserId) && realname != null && !realname.isBlank()) {
            return realname;
        }
        return username;
    }

    /** 便捷重载：查看者取当前登录用户（可能为 null=匿名）。 */
    public String displayName(String username, String realname, Long targetUserId) {
        return displayName(username, realname, targetUserId, AuthUtils.currentUser());
    }

    /** 单请求内缓存的「教师/管理员」用户 id 集合。 */
    private Set<Long> staffUserIds() {
        Set<Long> cached = REQ_STAFF_CACHE.get();
        if (cached == null) {
            cached = roleService.staffUserIds();
            REQ_STAFF_CACHE.set(cached);
        }
        return cached;
    }

    /** 由过滤器在请求结束时清理（防止线程复用串数据）。 */
    public static void clearRequestCache() {
        REQ_STAFF_CACHE.remove();
    }
}
