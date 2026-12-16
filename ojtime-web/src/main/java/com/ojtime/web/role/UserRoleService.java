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
import com.ojtime.web.clazz.TeachingScope;
import org.springframework.security.access.AccessDeniedException;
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

    static final String STUDENT = "学生";
    static final String RESTRICTED_STUDENT = "受限学生";
    static final String TEACHER = "教师";
    static final String TEACHER_PLUS = "教师plus";
    private static final String RETIRED_REVIEW = "审核组（已停用）";

    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final UserMapper userMapper;
    private final RolePermissionResolver permissionResolver;
    private final TeachingScope teachingScope;

    public UserRoleService(RoleMapper roleMapper,
                           UserRoleMapper userRoleMapper,
                           UserMapper userMapper,
                           RolePermissionResolver permissionResolver,
                           TeachingScope teachingScope) {
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.userMapper = userMapper;
        this.permissionResolver = permissionResolver;
        this.teachingScope = teachingScope;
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
        CurrentUser actor = PermissionService.requireAny(PermKeys.ROLE_MANAGE, PermKeys.USER_ROLE_ASSIGN);
        boolean limited = !PermissionService.has(actor, PermKeys.ROLE_MANAGE);
        User user = lockUser(userId);
        if (user == null) throw new ResourceNotFoundException("用户不存在: id=" + userId);
        if (permissionResolver.isProtectedUser(user)) {
            throw new IllegalArgumentException("站点所有者和系统账号的角色不可修改");
        }
        if (limited && !canAssignStudent(actor, user)) {
            throw new AccessDeniedException("只能调整本人负责教学班内学生的基础角色");
        }
        Set<Long> selected = requestedRoles(req == null ? null : req.getRoleIds(), limited);
        List<UserRole> links = userRoleMapper.selectList(
                new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, userId));
        Set<Long> current = new LinkedHashSet<>(links.stream().map(UserRole::getRoleId).toList());
        AuditContext.put("beforeRoles", links);
        updateRoles(userId, current, targetRoles(selected, current, limited, false, new RolePolicy()));
        return getUserRoles(userId);
    }

    /**
     * 批量设置用户角色（阶段42）：追加（append）/ 覆盖（replace）。
     *
     * <p>角色管理员可全量调整，教师只可切换负责班级学生的基础角色。</p>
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
        CurrentUser actor = PermissionService.requireAny(PermKeys.ROLE_MANAGE, PermKeys.USER_ROLE_ASSIGN);
        if (req == null) throw new IllegalArgumentException("请求体不能为空");
        List<Long> rawUserIds = req.getUserIds();
        if (rawUserIds == null || rawUserIds.isEmpty()) throw new IllegalArgumentException("userIds 不能为空");
        if (rawUserIds.size() > MAX_BATCH_USERS) throw new IllegalArgumentException("单次批量上限为 " + MAX_BATCH_USERS + " 个用户");
        if (rawUserIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("userIds 含非法元素");
        }

        boolean restricted = !PermissionService.has(actor, PermKeys.ROLE_MANAGE);
        String mode = req.getMode() == null ? "" : req.getMode().trim().toLowerCase(java.util.Locale.ROOT);
        if (!MODE_APPEND.equals(mode) && !MODE_REPLACE.equals(mode)) {
            throw new IllegalArgumentException("mode 取值非法（append / replace）");
        }
        Set<Long> roleIds = requestedRoles(req.getRoleIds(), restricted);
        if (MODE_APPEND.equals(mode) && roleIds.isEmpty()) throw new IllegalArgumentException("追加时请选择角色");
        List<Long> userIds = rawUserIds.stream().distinct().sorted().toList();
        RolePolicy policy = new RolePolicy();

        BatchRolesResultVO vo = new BatchRolesResultVO();
        vo.setMode(mode);
        vo.setRequested(userIds.size());
        Map<Long, String> nameCache = new LinkedHashMap<>();

        for (Long uid : userIds) {
            User u = lockUser(uid);
            if (u == null) {
                vo.getSkipped().add(skip(uid, null, "用户不存在"));
                continue;
            }
            // 受保护账号（站点所有者 / 系统账号）：绝不改动其角色
            if (permissionResolver.isProtectedUser(u)) {
                vo.getSkipped().add(skip(uid, u.getUsername(), "受保护账号（站点所有者/系统账号）不可被批量改角色"));
                continue;
            }
            if (restricted && !canAssignStudent(actor, u)) {
                vo.getSkipped().add(skip(uid, u.getUsername(), "只能调整本人负责教学班内学生的基础角色"));
                continue;
            }

            Set<Long> current = new LinkedHashSet<>();
            for (UserRole l : userRoleMapper.selectList(
                    new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, uid))) {
                if (l.getRoleId() != null) {
                    current.add(l.getRoleId());
                }
            }

            Set<Long> target = targetRoles(roleIds, current, restricted, MODE_APPEND.equals(mode), policy);
            Set<Long> added = new LinkedHashSet<>(target);
            added.removeAll(current);
            Set<Long> removed = new LinkedHashSet<>(current);
            removed.removeAll(target);
            updateRoles(uid, current, target);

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
        Long student = findRoleIdByName(STUDENT);
        if (roleId.equals(student)) {
            Long restricted = findRoleIdByName(RESTRICTED_STUDENT);
            if (restricted != null && userRoleMapper.exists(new LambdaQueryWrapper<UserRole>()
                    .eq(UserRole::getUserId, userId).eq(UserRole::getRoleId, restricted))) return;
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

    private User lockUser(long id) {
        return userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getId, id).last("FOR UPDATE"));
    }

    private boolean canAssignStudent(CurrentUser actor, User target) {
        return !actor.id().equals(target.getId())
                && !RolePermissions.canSeeRealname(permissionResolver.effectivePermissions(target.getId(), target.getPermission()))
                && teachingScope.managesStudent(actor, target.getId());
    }

    private Set<Long> requestedRoles(List<Long> ids, boolean limited) {
        Set<Long> result = new LinkedHashSet<>();
        if (ids != null) {
            for (Long id : ids) {
                if (id == null || id <= 0) throw new IllegalArgumentException("角色编号无效");
                result.add(id);
            }
        }
        if (limited && result.size() != 1) throw new IllegalArgumentException("请选择学生或受限学生");
        if (result.isEmpty()) return result;
        List<Role> roles = roleMapper.selectBatchIds(result);
        if (roles.size() != result.size()) throw new IllegalArgumentException("存在无效的角色编号");
        for (Role role : roles) {
            if (RETIRED_REVIEW.equals(role.getName())) throw new IllegalArgumentException("历史审核组已停用");
            if (limited && (!(STUDENT.equals(role.getName()) || RESTRICTED_STUDENT.equals(role.getName()))
                    || permissionResolver.parsePermissions(role.getPermissions()).stream().anyMatch(p -> !RolePermissions.isUniversal(p)))) {
                throw new AccessDeniedException("教师只能分配学生或受限学生角色");
            }
        }
        return result;
    }

    private final class RolePolicy {
        private final Long student = findRoleIdByName(STUDENT);
        private final Long restricted = findRoleIdByName(RESTRICTED_STUDENT);
        private final Long teacher = findRoleIdByName(TEACHER);
        private final Long teacherPlus = findRoleIdByName(TEACHER_PLUS);
    }

    private static Set<Long> targetRoles(Set<Long> selected, Set<Long> current, boolean limited, boolean append,
                                         RolePolicy policy) {
        Set<Long> target = new LinkedHashSet<>();
        if (limited || append) target.addAll(current);
        target.addAll(selected);
        if (policy.restricted != null && selected.contains(policy.restricted)) {
            target.remove(policy.student);
        } else if (policy.student != null && selected.contains(policy.student)) {
            target.remove(policy.restricted);
        } else if (policy.restricted != null && target.contains(policy.restricted)) {
            target.remove(policy.student);
        }
        if (policy.teacher != null && policy.teacherPlus != null && target.contains(policy.teacherPlus)) {
            target.add(policy.teacher);
        }
        return target;
    }

    private void updateRoles(long userId, Set<Long> current, Set<Long> target) {
        Set<Long> removed = new LinkedHashSet<>(current);
        removed.removeAll(target);
        if (!removed.isEmpty()) {
            userRoleMapper.delete(new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, userId)
                    .in(UserRole::getRoleId, removed));
        }
        for (Long roleId : target) {
            if (!current.contains(roleId)) userRoleMapper.insertIgnore(userId, roleId);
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
