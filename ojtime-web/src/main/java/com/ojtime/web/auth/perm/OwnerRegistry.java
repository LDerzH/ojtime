package com.ojtime.web.auth.perm;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 站点身份登记表（阶段32；阶段194 拆分「站点所有者」与「系统账号」）。
 *
 * <p><b>业务约定（站长 2026-10-05 明确）</b>：</p>
 * <ul>
 *   <li><b>站点所有者（Owner）</b>——{@code LDerzH} 是<b>唯一</b>站点所有者：权限恒为管理员全集，
 *       不受角色影响、不可被降权/删角色/禁用/重置密码/改名。</li>
 *   <li><b>系统账号（System）</b>——{@code admin} 是「系统账号」：用于发送系统类消息（审计告警私信、
 *       系统禁言等）。<b>权限仍恒为全量（与 owner 同等）</b>，但身份标识是「系统账号」而非「所有者」；
 *       同样受「不可降权/删角色/禁用/重置密码/改名」保护。</li>
 *   <li>二者区别仅在<b>语义标注</b>（is_owner vs is_system），权限与保护行为完全一致。</li>
 * </ul>
 *
 * <p>判定以 {@code users.is_owner} / {@code users.is_system} 列为准，本类的
 * {@link #isOwnerUsername(String)} / {@link #isSystemUsername(String)} 作为「按用户名」的可复用兜底判定，
 * 供数据迁移 / 用户导入 / 异常回退等场景复用。</p>
 *
 * <p><b>为什么按 username 而不是 id 判定</b>：数据重导（Hydro → 自研）后用户 id 可能变化，
 * 但用户名稳定。因此迁移与导入逻辑一律按 username 置位，保证重导后身份不丢。</p>
 */
public final class OwnerRegistry {

    private OwnerRegistry() {
    }

    /**
     * 站点所有者用户名白名单（精确匹配，区分大小写，避免误伤「形近」账号）。
     * <p><b>仅 LDerzH 为站点所有者</b>。新增/变更所有者：改这里 + {@code schema-stage194-user-system.sql}
     * 的迁移语句 + 导入脚本常量，三处保持一致。</p>
     */
    public static final Set<String> OWNER_USERNAMES =
            Collections.unmodifiableSet(new LinkedHashSet<>(Set.of("LDerzH")));

    /**
     * 系统账号用户名白名单（精确匹配，区分大小写）。
     * <p>{@code admin} 为系统账号：权限恒为全量（与 owner 同等），用于发系统类消息，
     * 但不是「站点所有者」。</p>
     */
    public static final Set<String> SYSTEM_USERNAMES =
            Collections.unmodifiableSet(new LinkedHashSet<>(Set.of("admin")));

    /** 用户名是否为站点所有者（owner）。 */
    public static boolean isOwnerUsername(String username) {
        return username != null && OWNER_USERNAMES.contains(username.trim());
    }

    /** 用户名是否为系统账号（system）。 */
    public static boolean isSystemUsername(String username) {
        return username != null && SYSTEM_USERNAMES.contains(username.trim());
    }

    /** 站点所有者用户名集合（供迁移脚本/文档展示）。 */
    public static Set<String> ownerUsernames() {
        return OWNER_USERNAMES;
    }

    /** 系统账号用户名集合（供迁移脚本/文档展示）。 */
    public static Set<String> systemUsernames() {
        return SYSTEM_USERNAMES;
    }

    /** 所有者/系统账号的权限点集合 = 管理员全集（{@link RolePermissions#of(Integer)} 的 100 档）。 */
    public static Set<String> fullPermissions() {
        return RolePermissions.of(100);
    }
}
