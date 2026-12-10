package com.ojtime.web.role;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.admin.dto.BatchRolesItemVO;
import com.ojtime.web.admin.dto.BatchRolesRequest;
import com.ojtime.web.admin.dto.BatchRolesResultVO;
import com.ojtime.web.admin.dto.BatchRolesSkipVO;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.dto.RoleAssignRequest;
import com.ojtime.web.role.dto.RoleBriefVO;
import com.ojtime.web.role.dto.UserRolesVO;
import com.ojtime.web.role.entity.Role;
import com.ojtime.web.role.entity.UserRole;
import com.ojtime.web.role.mapper.RoleMapper;
import com.ojtime.web.role.mapper.UserRoleMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户 ↔ 角色服务（自 {@link RoleService} 抽出）：用户角色查询 / 覆盖 / 批量设置，
 * 以及按角色查用户、按角色名查 id、幂等挂角色等。
 *
 * <p>站点所有者判定与角色实体查询委托 {@link RolePermissionResolver}。</p>
 */
@Service
public class UserRoleService {

    private static final String MODE_APPEND = "append";
    private static final String MODE_REPLACE = "replace";

    /** 单次批量设置角色的用户数上限。 */
    private static final int MAX_BATCH_USERS = 500;

    /**
     * 「提权」权限点黑名单：教师级角色分配者不可分配包含以下权限点的角色。
     *
     * <p>覆盖身份标识、角色管理、用户管理三类提权通道，防止教师通过分配角色绕过权限体系。</p>
     */
    private static final Set<String> ELEVATED_PERMS = Set.of(
            PermKeys.IDENTITY_TEACHER,
            PermKeys.IDENTITY_ADMIN,
            PermKeys.ROLE_MANAGE,
            PermKeys.USER_MANAGE
    );

    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final UserMapper userMapper;
    private final RolePermissionResolver permissionResolver;

    public UserRoleService(RoleMapper roleMapper,
                           UserRoleMapper userRoleMapper,
                           UserMapper userMapper,
                           RolePermissionResolver permissionResolver) {
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.userMapper = userMapper;
        this.permissionResolver = permissionResolver;
    }

    // ==================================================================
    // 用户 ↔ 角色
    // ==================================================================

    /** 某用户的角色列表。 */
    public UserRolesVO getUserRoles(Long userId) {
        List<Role> roles = permissionResolver.rolesOfUser(userId);
        UserRolesVO vo = new UserRolesVO();
        vo.setUserId(userId);
        vo.setRoles(toBriefs(roles));
        List<Long> ids = new ArrayList<>();
        for (Role r : roles) {
            ids.add(r.getId());
        }
        vo.setRoleIds(ids);
        vo.setIsOwner(permissionResolver.isOwner(userId));
        vo.setIsSystem(permissionResolver.isSystem(userId));
        return vo;
    }

    /** 全量覆盖某用户的角色（roleIds 为 null → 视为空列表）。 */
    @Audit(action = "user.roles.set", targetType = "user", idArg = 0)
    @Transactional
    public UserRolesVO setUserRoles(Long userId, RoleAssignRequest req) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
        // 受保护账号（站点所有者 / 系统账号）：不可修改其角色（权限恒为全量，配置空角色也不生效）
        if (permissionResolver.isProtectedUser(user)) {
            throw new IllegalArgumentException("受保护账号（站点所有者/系统账号）不可修改角色（权限恒为全量）");
        }
        // 教师级角色分配者：越权检查
        checkRestrictedAssignment(user, req == null ? null : req.getRoleIds());
        Set<Long> ids = new LinkedHashSet<>();
        if (req != null && req.getRoleIds() != null) {
            for (Long rid : req.getRoleIds()) {
                if (rid != null) {
                    ids.add(rid);
                }
            }
        }
        // 校验角色存在
        if (!ids.isEmpty()) {
            List<Role> found = roleMapper.selectBatchIds(ids);
            if (found.size() != ids.size()) {
                throw new IllegalArgumentException("存在无效的角色 id");
            }
        }
        AuditContext.put("beforeRoles", userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, userId)));
        userRoleMapper.delete(new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, userId));
        for (Long rid : ids) {
            UserRole ur = new UserRole();
            ur.setUserId(userId);
            ur.setRoleId(rid);
            userRoleMapper.insert(ur);
        }
        return getUserRoles(userId);
    }

    /**
     * 批量设置用户角色（阶段42）：追加（append）/ 覆盖（replace）。
     *
     * <p>权限点 {@link PermKeys#USER_MANAGE}（非管理员 → 403）。</p>
     *
     * <p><b>安全底线</b>：站点所有者（{@code is_owner=true}，LDerzH / admin）一律<b>跳过</b>、
     * 绝不改动其角色，并在返回 {@code skipped} 中明确标注（不静默）。</p>
     *
     * <p><b>参数校验</b>：{@code userIds} 空 / 含非法元素 → 400；{@code mode} 非 append|replace → 400；
     * {@code roleIds} 含非法元素 / 不存在的角色 id → 400；append 模式 {@code roleIds} 为空 → 400；
     * replace 模式 {@code roleIds} 为空 → 允许（等于清空所选用户角色）。</p>
     *
     * <p><b>幂等</b>：重复执行同一操作时无新增/移除，计入 {@code unchanged}；整个操作在单事务内完成。</p>
     *
     * @param req 请求体（userIds / roleIds / mode）
     * @return 统计 + 逐人明细 + 跳过清单
     */
    @Audit(action = "user.roles.batch", targetType = "user")
    @Transactional
    public BatchRolesResultVO batchSetRoles(BatchRolesRequest req) {
        PermissionService.requireAny(PermKeys.USER_MANAGE, PermKeys.USER_ROLE_ASSIGN);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        List<Long> rawUserIds = req.getUserIds();
        if (rawUserIds == null || rawUserIds.isEmpty()) {
            throw new IllegalArgumentException("userIds 不能为空");
        }
        if (rawUserIds.size() > MAX_BATCH_USERS) {
            throw new IllegalArgumentException("单次批量上限为 " + MAX_BATCH_USERS + " 个用户");
        }

        // 教师级角色分配者：先校验所有目标角色是否越权（避免逐条报错）
        boolean restricted = isRestrictedAssigner();
        if (restricted && req.getRoleIds() != null && !req.getRoleIds().isEmpty()) {
            validateRolesNotElevated(new LinkedHashSet<>(req.getRoleIds()));
        }

        String mode = req.getMode() == null ? "" : req.getMode().trim().toLowerCase();
        if (!MODE_APPEND.equals(mode) && !MODE_REPLACE.equals(mode)) {
            throw new IllegalArgumentException("mode 取值非法（append / replace）: " + req.getMode());
        }

        // userIds：去重 + 校验非法元素
        Set<Long> userIds = new LinkedHashSet<>();
        for (Long id : rawUserIds) {
            if (id == null || id <= 0) {
                throw new IllegalArgumentException("userIds 含非法元素");
            }
            userIds.add(id);
        }

        // roleIds：去重 + 校验非法元素 + 校验存在性
        Set<Long> roleIds = new LinkedHashSet<>();
        if (req.getRoleIds() != null) {
            for (Long rid : req.getRoleIds()) {
                if (rid == null || rid <= 0) {
                    throw new IllegalArgumentException("roleIds 含非法元素");
                }
                roleIds.add(rid);
            }
        }
        if (!roleIds.isEmpty()) {
            List<Role> found = roleMapper.selectBatchIds(roleIds);
            if (found.size() != roleIds.size()) {
                throw new IllegalArgumentException("存在无效的角色 id");
            }
        }
        if (MODE_APPEND.equals(mode) && roleIds.isEmpty()) {
            throw new IllegalArgumentException("追加模式下 roleIds 不能为空");
        }

        BatchRolesResultVO vo = new BatchRolesResultVO();
        vo.setMode(mode);
        vo.setRequested(userIds.size());
        Map<Long, String> nameCache = new LinkedHashMap<>();

        for (Long uid : userIds) {
            User u = userMapper.selectById(uid);
            if (u == null) {
                vo.getSkipped().add(skip(uid, null, "用户不存在"));
                continue;
            }
            // 受保护账号（站点所有者 / 系统账号）：绝不改动其角色
            if (permissionResolver.isProtectedUser(u)) {
                vo.getSkipped().add(skip(uid, u.getUsername(), "受保护账号（站点所有者/系统账号）不可被批量改角色"));
                continue;
            }
            // 教师级角色分配者：不能改教师/管理员的角色
            if (restricted) {
                Set<String> targetPerms = permissionResolver.effectivePermissions(uid, u.getPermission());
                if (RolePermissions.canSeeRealname(targetPerms)) {
                    vo.getSkipped().add(skip(uid, u.getUsername(), "教师/管理员身份的用户不可被教师级分配者修改角色"));
                    continue;
                }
            }

            Set<Long> current = new LinkedHashSet<>();
            for (UserRole l : userRoleMapper.selectList(
                    new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, uid))) {
                if (l.getRoleId() != null) {
                    current.add(l.getRoleId());
                }
            }

            Set<Long> added = new LinkedHashSet<>();
            Set<Long> removed = new LinkedHashSet<>();
            for (Long rid : roleIds) {
                if (!current.contains(rid)) {
                    added.add(rid);
                }
            }
            if (MODE_REPLACE.equals(mode)) {
                for (Long rid : current) {
                    if (!roleIds.contains(rid)) {
                        removed.add(rid);
                    }
                }
                userRoleMapper.delete(new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, uid));
                for (Long rid : roleIds) {
                    UserRole ur = new UserRole();
                    ur.setUserId(uid);
                    ur.setRoleId(rid);
                    userRoleMapper.insert(ur);
                }
            } else {
                for (Long rid : added) {
                    userRoleMapper.insertIgnore(uid, rid);
                }
            }

            if (added.isEmpty() && removed.isEmpty()) {
                vo.setUnchanged(vo.getUnchanged() + 1);
            } else {
                vo.setAffected(vo.getAffected() + 1);
            }

            BatchRolesItemVO item = new BatchRolesItemVO();
            item.setUserId(uid);
            item.setUsername(u.getUsername());
            for (Long rid : added) {
                item.getAdded().add(brief(rid, nameCache));
            }
            for (Long rid : removed) {
                item.getRemoved().add(brief(rid, nameCache));
            }
            item.setRoles(toBriefs(permissionResolver.rolesOfUser(uid)));
            vo.getDetails().add(item);
        }
        return vo;
    }

    /**
     * 全部「身份为教师/管理员」的用户 id 集合（阶段55）：持有身份标识点
     * （{@code identity.teacher} / {@code identity.admin}）的任一角色的用户。
     *
     * <p>供 {link RealnameMasker} 判定「被查看者是否教师」（教师真名始终对学生可见）。
     * 教师/管理员数量很少，逐请求计算开销可忽略。</p>
     */
    public java.util.Set<Long> staffUserIds() {
        java.util.Set<Long> out = new java.util.LinkedHashSet<>();
        for (Long uid : userRoleMapper.selectStaffUserIds()) {
            if (uid != null) {
                out.add(uid);
            }
        }
        return out;
    }

    private BatchRolesSkipVO skip(Long userId, String username, String reason) {
        BatchRolesSkipVO vo = new BatchRolesSkipVO();
        vo.setUserId(userId);
        vo.setUsername(username);
        vo.setReason(reason);
        return vo;
    }

    /** 取角色简介（带名称缓存，避免重复查询）。 */
    private RoleBriefVO brief(Long roleId, Map<Long, String> nameCache) {
        if (roleId == null) {
            return null;
        }
        String name = nameCache.get(roleId);
        if (name == null) {
            Role r = roleMapper.selectById(roleId);
            name = r == null ? ("#" + roleId) : r.getName();
            nameCache.put(roleId, name);
        }
        RoleBriefVO b = new RoleBriefVO();
        b.setId(roleId);
        b.setName(name);
        return b;
    }

    /**
     * 按角色名查找角色 id（找不到或名称为空返回 {@code null}）。
     *
     * <p>供「管理员单个添加用户」等需要自动挂内置「学生」角色的场景复用。</p>
     */
    public Long findRoleIdByName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        Role r = roleMapper.selectOne(new LambdaQueryWrapper<Role>()
                .eq(Role::getName, name.trim()).last("LIMIT 1"));
        return r == null ? null : r.getId();
    }

    /**
     * 给用户挂角色（幂等：{@code ON CONFLICT DO NOTHING}）。
     *
     * @param userId 用户 id
     * @param roleId 角色 id（null 则忽略）
     */
    public void assignRole(Long userId, Long roleId) {
        if (userId == null || roleId == null) {
            return;
        }
        userRoleMapper.insertIgnore(userId, roleId);
    }

    /**
     * 某角色绑定的全部用户 id（供名册「角色筛选」按真实角色过滤）。
     *
     * <p>roleId 为空 → 空列表；无用户挂该角色 → 空列表（调用方据此返回空页）。</p>
     */
    public List<Long> userIdsOfRole(Long roleId) {
        List<Long> ids = new ArrayList<>();
        if (roleId == null) {
            return ids;
        }
        List<UserRole> links = userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRole>().eq(UserRole::getRoleId, roleId));
        for (UserRole l : links) {
            if (l.getUserId() != null) {
                ids.add(l.getUserId());
            }
        }
        return ids;
    }

    /** 批量取多个用户的角色（供学生名册列表，避免 N+1）。 */
    public Map<Long, List<RoleBriefVO>> rolesByUsers(List<Long> userIds) {
        Map<Long, List<RoleBriefVO>> map = new LinkedHashMap<>();
        if (userIds == null || userIds.isEmpty()) {
            return map;
        }
        for (Long uid : userIds) {
            map.put(uid, new ArrayList<>());
        }
        List<UserRole> links = userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRole>().in(UserRole::getUserId, userIds));
        if (links.isEmpty()) {
            return map;
        }
        Set<Long> roleIds = new LinkedHashSet<>();
        for (UserRole l : links) {
            roleIds.add(l.getRoleId());
        }
        Map<Long, String> nameById = new LinkedHashMap<>();
        for (Role r : roleMapper.selectBatchIds(roleIds)) {
            nameById.put(r.getId(), r.getName());
        }
        for (UserRole l : links) {
            List<RoleBriefVO> list = map.get(l.getUserId());
            if (list == null) {
                continue;
            }
            String nm = nameById.get(l.getRoleId());
            if (nm == null) {
                continue;
            }
            RoleBriefVO b = new RoleBriefVO();
            b.setId(l.getRoleId());
            b.setName(nm);
            list.add(b);
        }
        return map;
    }

    // ==================================================================
    // 越权检查（教师级角色分配者）
    // ==================================================================

    /**
     * 当前用户是否为「教师级角色分配者」：持有 {@code user.role.assign} 但不持有
     * {@code user.manage} 也不持有 {@code role.manage}（即非管理员）。
     */
    private boolean isRestrictedAssigner() {
        CurrentUser cu = AuthUtils.currentUser();
        if (cu == null) return false;
        return cu.hasPermission(PermKeys.USER_ROLE_ASSIGN)
                && !cu.hasPermission(PermKeys.USER_MANAGE)
                && !cu.hasPermission(PermKeys.ROLE_MANAGE);
    }

    /**
     * 教师级角色分配越权检查：
     * <ol>
     *   <li>目标用户不能是教师/管理员身份</li>
     *   <li>要分配的角色不能包含提权权限点（{@link #ELEVATED_PERMS}）</li>
     * </ol>
     *
     * <p>管理员（持有 user.manage 或 role.manage）不受此限制。</p>
     */
    private void checkRestrictedAssignment(User targetUser, List<Long> roleIds) {
        if (!isRestrictedAssigner()) {
            return;
        }
        // 1. 目标用户不能是教师/管理员身份
        Set<String> targetPerms = permissionResolver.effectivePermissions(targetUser.getId(), targetUser.getPermission());
        if (RolePermissions.canSeeRealname(targetPerms)) {
            throw new IllegalArgumentException("无权修改教师/管理员身份用户的角色");
        }
        // 2. 要分配的角色不能包含提权权限点
        if (roleIds != null && !roleIds.isEmpty()) {
            validateRolesNotElevated(new LinkedHashSet<>(roleIds));
        }
    }

    /** 校验一批角色均不含提权权限点，否则抛异常。 */
    private void validateRolesNotElevated(Set<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) return;
        List<Role> roles = roleMapper.selectBatchIds(roleIds);
        for (Role r : roles) {
            List<String> perms = parseRolePermissions(r);
            for (String p : perms) {
                if (ELEVATED_PERMS.contains(p)) {
                    throw new IllegalArgumentException(
                            "角色「" + r.getName() + "」包含提权权限点「" + p + "」，教师级分配者不可分配该角色");
                }
            }
        }
    }

    /** 解析角色的权限点 JSON；异常/空 → 空列表。 */
    private List<String> parseRolePermissions(Role r) {
        if (r == null || r.getPermissions() == null || r.getPermissions().isBlank()) {
            return new ArrayList<>();
        }
        try {
            @SuppressWarnings("unchecked")
            List<String> list = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readValue(r.getPermissions(), List.class);
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private List<RoleBriefVO> toBriefs(List<Role> roles) {
        List<RoleBriefVO> out = new ArrayList<>(roles.size());
        for (Role r : roles) {
            RoleBriefVO b = new RoleBriefVO();
            b.setId(r.getId());
            b.setName(r.getName());
            out.add(b);
        }
        return out;
    }
}
