package com.ojtime.web.role;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.perm.PermKeys;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.perm.OwnerRegistry;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.entity.Role;
import com.ojtime.web.role.entity.UserRole;
import com.ojtime.web.role.mapper.RoleMapper;
import com.ojtime.web.role.mapper.UserRoleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 权限解析器（自 {@link RoleService} 抽出）：站点所有者/系统账号判定 + 用户角色实体查询 +
 * <b>权限点并集解析</b>。
 *
 * <p><b>权限解析（关键路径）</b>：{@link #effectivePermissions(Long, Integer)} 取该用户全部角色的
 * 权限点并集。若该用户没有任何角色记录，则返回<b>空权限集</b>——阶段48 起档位回退已废除
 * （旧行为会回退到 {@code users.permission} 档位映射，导致「档位越权」）。此方法在 JWT 过滤器
 * 每次请求被调用；任何异常也一律回退到<b>空集</b>（安全侧收敛，绝不放权）。</p>
 *
 * <p><b>阶段194</b>：区分「站点所有者（owner，LDerzH）」与「系统账号（system，admin）」。
 * 二者<b>权限均恒为全量</b>（{@link OwnerRegistry#fullPermissions()}），且均受「不可降权/删角色/
 * 禁用/重置密码/改名」保护；区别仅在身份标注（is_owner vs is_system）。</p>
 *
 * <p>说明：本类只读，不做任何写操作；对外方法签名与返回均与抽出前保持一致。</p>
 */
@Service
public class RolePermissionResolver {

    private static final Logger log = LoggerFactory.getLogger(RolePermissionResolver.class);

    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final UserMapper userMapper;
    private final ObjectMapper objectMapper;

    public RolePermissionResolver(RoleMapper roleMapper,
                                  UserRoleMapper userRoleMapper,
                                  UserMapper userMapper,
                                  ObjectMapper objectMapper) {
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.userMapper = userMapper;
        this.objectMapper = objectMapper;
    }

    // ==================================================================
    // 权限解析（供 JwtAuthenticationFilter / AuthService 使用）
    // ==================================================================

    /**
     * 解析某用户的有效权限点集合 = 其全部角色权限点的并集。
     *
     * <p><b>阶段48</b>：无角色的用户返回<b>空集</b>（不再回退 {@code users.permission} 档位）；
     * 异常时亦回退空集（安全收敛）。</p>
     *
     * <p><b>阶段194</b>：站点所有者（LDerzH）<b>或</b>系统账号（admin）恒为<b>全量权限</b>，
     * 不查角色、不受角色影响。</p>
     *
     * @param userId     用户 id
     * @param permission <b>兼容参数（已不使用）</b>：旧档位（0/10/100）。保留以兼容调用方签名，
     *                   内部不再据此做任何权限推导。
     * @return 非 null 的权限点集合（永不为 null；无角色/异常 → 空集）
     */
    public Set<String> effectivePermissions(Long userId, Integer permission) {
        try {
            // 站点所有者（LDerzH）或系统账号（admin）：权限恒为全量，不查角色、不受角色影响
            // （阶段32 / 阶段194）
            if (isOwner(userId) || isSystem(userId)) {
                return new LinkedHashSet<>(OwnerRegistry.fullPermissions());
            }
            List<Role> roles = rolesOfUser(userId);
            boolean restrictedStudent = roles.stream().anyMatch(r -> UserRoleService.RESTRICTED_STUDENT.equals(r.getName()));
            Set<String> union = new LinkedHashSet<>();
            for (Role r : roles) {
                if (restrictedStudent && UserRoleService.STUDENT.equals(r.getName())) continue;
                union.addAll(parsePermissions(r.getPermissions()));
            }
            boolean student = roles.stream().anyMatch(r -> UserRoleService.STUDENT.equals(r.getName()));
            if (student && !restrictedStudent && !RolePermissions.canSeeRealname(union)) {
                StudentCommunityGrant grant = userRoleMapper.studentCommunityGrant(userId);
                if (grant != null) {
                    if (grant.solutionReview()) union.add(PermKeys.SOLUTION_REVIEW_CAMPUS);
                    if (grant.problemEdit()) union.add(PermKeys.PROBLEM_CONTRIBUTE_CAMPUS);
                    if (grant.problemData()) union.add(PermKeys.PROBLEM_DATA_CAMPUS);
                    if (grant.recordRejudge()) union.add(PermKeys.RECORD_REJUDGE_CAMPUS);
                    if (grant.discussReview()) union.add(PermKeys.DISCUSS_REVIEW_CAMPUS);
                    if (grant.contentReview()) union.add(PermKeys.CONTENT_REVIEW_CAMPUS);
                }
            }
            // 权限 = 各角色授予并集（阶段48：档位回退已废；阶段50：排除权限 deny 机制已废除）。
            // 不做减法；无角色 → union 为空集。Owner/System 在上面已返回全量。
            return union;
        } catch (Exception e) {
            // 表缺失 / 查询异常 → 安全回退到「空集」（绝不放权）
            log.debug("解析用户角色权限失败，回退空集: userId={}, err={}", userId, e.toString());
            return new LinkedHashSet<>();
        }
    }

    /**
     * 某用户是否为站点所有者（阶段32）：以 {@code users.is_owner} 为准，
     * 并以 {@link OwnerRegistry#isOwnerUsername(String)} 按用户名兜底
     * （移民/重导后即便列尚未回填也不丢保护）。异常一律吞掉返回 false。
     */
    public boolean isOwner(Long userId) {
        if (userId == null) {
            return false;
        }
        try {
            User u = userMapper.selectById(userId);
            return isOwnerUser(u);
        } catch (Exception e) {
            log.debug("判定站点所有者失败: userId={}, err={}", userId, e.toString());
            return false;
        }
    }

    /** 判断用户实体是否站点所有者（is_owner 列 或 用户名白名单）。 */
    public boolean isOwnerUser(User u) {
        if (u == null) {
            return false;
        }
        return Boolean.TRUE.equals(u.getIsOwner()) || OwnerRegistry.isOwnerUsername(u.getUsername());
    }

    /**
     * 某用户是否为系统账号（阶段194）：以 {@code users.is_system} 为准，
     * 并以 {@link OwnerRegistry#isSystemUsername(String)} 按用户名兜底。异常一律吞掉返回 false。
     */
    public boolean isSystem(Long userId) {
        if (userId == null) {
            return false;
        }
        try {
            User u = userMapper.selectById(userId);
            return isSystemUser(u);
        } catch (Exception e) {
            log.debug("判定系统账号失败: userId={}, err={}", userId, e.toString());
            return false;
        }
    }

    /** 判断用户实体是否为系统账号（is_system 列 或 用户名白名单）。 */
    public boolean isSystemUser(User u) {
        if (u == null) {
            return false;
        }
        return Boolean.TRUE.equals(u.getIsSystem()) || OwnerRegistry.isSystemUsername(u.getUsername());
    }

    /**
     * 是否为「受保护账号」（阶段194）：站点所有者 <b>或</b> 系统账号。
     * 二者均【不可降权 / 不可删角色 / 不可禁用 / 不可被他人重置密码 / 不可改名】。
     */
    public boolean isProtected(Long userId) {
        return isOwner(userId) || isSystem(userId);
    }

    /** 判断用户实体是否为「受保护账号」（站点所有者 或 系统账号）。 */
    public boolean isProtectedUser(User u) {
        return isOwnerUser(u) || isSystemUser(u);
    }

    /** 某用户的角色实体列表（按 sort, id 排序）。 */
    public List<Role> rolesOfUser(Long userId) {
        if (userId == null) {
            return List.of();
        }
        List<UserRole> links = userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, userId));
        if (links.isEmpty()) {
            return List.of();
        }
        Set<Long> roleIds = new LinkedHashSet<>();
        for (UserRole l : links) {
            roleIds.add(l.getRoleId());
        }
        List<Role> roles = roleMapper.selectBatchIds(roleIds);
        roles.sort((a, b) -> {
            int s = Integer.compare(nz(a.getSort()), nz(b.getSort()));
            return s != 0 ? s : Long.compare(nz(a.getId()), nz(b.getId()));
        });
        return roles;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    /** 解析权限点 JSON 数组；异常/空 → 空列表。 */
    List<String> parsePermissions(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        } catch (Exception e) {
            log.warn("角色权限点 JSON 解析失败，按空处理: {}", json);
            return new ArrayList<>();
        }
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    private static long nz(Long v) {
        return v == null ? 0L : v;
    }
}
