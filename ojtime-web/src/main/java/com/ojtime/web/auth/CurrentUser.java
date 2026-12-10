package com.ojtime.web.auth;

import com.ojtime.web.auth.perm.RolePermissions;

import java.util.Set;

/**
 * 当前登录用户（从 JWT 解析出的轻量主体，放入 SecurityContext）。
 *
 * <p>只携带鉴权必需的最小字段，避免把整个 User 实体塞进安全上下文。</p>
 *
 * <p><b>阶段48（本次）：档位体系已废除</b>。鉴权<b>只看 {@link #permissions()}</b>
 * （该用户全部角色的权限点并集），所有语义判断不得再依赖 {@link #permission()}。</p>
 *
 * @param id          用户 id
 * @param username    用户名
 * @param permission  <b>兼容字段（无语义）</b>：0=学生 10=教师 100=管理员。保留仅为兼容
 *                    JWT/登录响应的字段结构，<b>任何鉴权逻辑都不得使用它</b>。
 * @param status      账号状态：0=正常 1=禁用
 * @param permissions 该用户全部角色的权限点并集（阶段31）。无角色的用户为<b>空集合</b>；
 *                    仍可能为 {@code null} 的场景是「未去数据库解析的轻量主体」
 *                    （如仅用于签发 JWT），此时权限判定一律视为无权限（不再回退档位）。
 */
public record CurrentUser(Long id, String username, int permission, int status, Set<String> permissions) {

    /**
     * 是否具备某权限点。
     *
     * @param key 权限点（见 {@code PermKeys}）
     * @return {@code permissions} 为 null 或不含该点 → false
     */
    public boolean hasPermission(String key) {
        return key != null && permissions != null && permissions.contains(key);
    }

    /**
     * 是否具备「教师及以上（员工）」能力。
     *
     * <p><b>与改造前 {@code permission >= 10} 等价</b>：实现为「权限点集合与员工级权限点全集
     * （={@code RolePermissions.staffKeys()}）有交集」。改造前教师/管理员的能力集恰好覆盖
     * 全部员工级点，学生档只含 4 个全员点（与员工级点无交集），故语义一致。</p>
     *
     * @return {@code permissions} 为 null / 空 → false
     */
    public boolean isStaff() {
        return RolePermissions.isStaff(permissions);
    }
}
