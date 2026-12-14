package com.ojtime.web.role;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.admin.dto.BatchRolesRequest;
import com.ojtime.web.admin.dto.BatchRolesResultVO;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.GuestRoleProvider;
import com.ojtime.web.auth.perm.PermCatalog;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.role.dto.RoleAssignRequest;
import com.ojtime.web.role.dto.RoleBriefVO;
import com.ojtime.web.role.dto.RoleCountRow;
import com.ojtime.web.role.dto.RoleUpsertRequest;
import com.ojtime.web.role.dto.RoleVO;
import com.ojtime.web.role.dto.UserRolesVO;
import com.ojtime.web.role.entity.Role;
import com.ojtime.web.role.entity.UserRole;
import com.ojtime.web.role.mapper.RoleMapper;
import com.ojtime.web.role.mapper.UserRoleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 角色服务（阶段31）：角色 CRUD + 用户-角色分配 + <b>权限点并集解析</b>。
 *
 * <p><b>门面（facade）</b>：本类保留角色 CRUD（{@link #list()} / {@link #create} /
 * {@link #update} / {@link #delete} / {@link #permissionCatalog()}）与相关私有工具；
 * 权限解析、站点所有者判定、用户角色实体查询已迁至 {@link RolePermissionResolver}，
 * 用户↔角色分配与批量设置已迁至 {@link UserRoleService}，本类仅作签名不变的委托转发，
 * 供既有调用方（JwtAuthenticationFilter / AuthService / AdminUserService /
 * AdminUserController / AdminRoleController）零改动使用。</p>
 *
 * <p><b>权限解析（关键路径，现由 {@link RolePermissionResolver} 承载）</b>：取该用户全部角色的
 * 权限点并集；若该用户没有任何角色记录，则返回<b>空权限集</b>（阶段48：档位回退已废除）。
 * 该方法在 JWT 过滤器每次请求被调用，异常一律回退空集（安全收敛）。</p>
 *
 * <p><b>阶段34</b>：放开「内置角色不可修改」限制 —— 所有角色（含内置学生/教师/管理员）
 * 均可自由创建 / 修改（名称、描述、排序、授予权限、排除权限）/ 删除。
 * 安全性由两点兜底：① Owner 恒全量；② 排除列表禁止 role.manage / user.manage。</p>
 */
@Service
public class RoleService {

    public List<com.ojtime.web.role.dto.RoleUserVO> listRoleUsers(Long roleId, int page) {
        if (roleMapper.selectById(roleId) == null) {
            throw new ResourceNotFoundException("角色不存在");
        }
        int safePage = Math.max(1, Math.min(page, 1000000));
        return userRoleMapper.listRoleUsers(roleId, 50, (safePage - 1) * 50);
    }

    private static final Logger log = LoggerFactory.getLogger(RoleService.class);

    private static final int MAX_NAME_LEN = 32;
    private static final int MAX_DESC_LEN = 255;

    private final RoleMapper roleMapper;
    private final UserRoleMapper userRoleMapper;
    private final ObjectMapper objectMapper;
    private final RolePermissionResolver permissionResolver;
    private final UserRoleService userRoleService;
    private final GuestRoleProvider guestRoleProvider;

    /** 受保护的内置角色名（不可删除 / 不可改名）：实名体系与游客身份的支柱角色。 */
    private static final java.util.Set<String> PROTECTED_ROLE_NAMES =
            java.util.Set.of("游客", "未实名组", "待审组");

    public RoleService(RoleMapper roleMapper,
                       UserRoleMapper userRoleMapper,
                       ObjectMapper objectMapper,
                       RolePermissionResolver permissionResolver,
                       UserRoleService userRoleService,
                       GuestRoleProvider guestRoleProvider) {
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.objectMapper = objectMapper;
        this.permissionResolver = permissionResolver;
        this.userRoleService = userRoleService;
        this.guestRoleProvider = guestRoleProvider;
    }

    // ==================================================================
    // 权限解析 / 站点所有者判定（委托 RolePermissionResolver）
    // ==================================================================

    /**
     * 解析某用户的有效权限点集合 = 其全部角色权限点的并集。
     *
     * @param userId     用户 id
     * @param permission <b>兼容参数（已不使用）</b>：旧档位（0/10/100），阶段48 起不再用作回退
     * @return 非 null 的权限点集合（永不为 null；无角色 → 空集）
     */
    /**
     * 是否为「教师身份」（{@code identity.teacher}）或「管理员身份」（{@code identity.admin}）。
     *
     * <p>口径（站长 2026-10-06）：只有持有身份标志点 {@code identity.teacher} /
     * {@code identity.admin} 才算教师/管理员身份；仅持有其它教师级权限点（如出题、比赛管理）
     * <b>不算</b>。用于「教师无年级」等身份相关判定。</p>
     */
    public boolean isTeacherIdentity(Long userId) {
        Set<String> perms = effectivePermissions(userId, null);
        return perms.contains(PermKeys.IDENTITY_TEACHER) || perms.contains(PermKeys.IDENTITY_ADMIN);
    }

    public Set<String> effectivePermissions(Long userId, Integer permission) {
        return permissionResolver.effectivePermissions(userId, permission);
    }

    /**
     * 某用户是否为站点所有者（阶段32）：以 {@code users.is_owner} 为准，
     * 并以用户名白名单兜底（移民/重导后即便列尚未回填也不丢保护）。
     */
    public boolean isOwner(Long userId) {
        return permissionResolver.isOwner(userId);
    }

    /** 判断用户实体是否站点所有者（is_owner 列 或 用户名白名单）。 */
    public boolean isOwnerUser(User u) {
        return permissionResolver.isOwnerUser(u);
    }

    /** 某用户是否为系统账号（阶段194）：is_system 列 或 OwnerRegistry 系统白名单。 */
    public boolean isSystem(Long userId) {
        return permissionResolver.isSystem(userId);
    }

    /** 判断用户实体是否为系统账号（is_system 列 或 用户名白名单）。 */
    public boolean isSystemUser(User u) {
        return permissionResolver.isSystemUser(u);
    }

    /** 是否为受保护账号（站点所有者 或 系统账号，阶段194）：不可降权/删角色/禁用/重置密码/改名。 */
    public boolean isProtected(Long userId) {
        return permissionResolver.isProtected(userId);
    }

    /** 判断用户实体是否为受保护账号（站点所有者 或 系统账号）。 */
    public boolean isProtectedUser(User u) {
        return permissionResolver.isProtectedUser(u);
    }

    /** 某用户的角色实体列表（按 sort, id 排序）。 */
    public List<Role> rolesOfUser(Long userId) {
        return permissionResolver.rolesOfUser(userId);
    }

    // ==================================================================
    // 角色 CRUD
    // ==================================================================

    /** 全部角色（含权限点数、绑定用户数），按 sort, id 排序。 */
    public List<RoleVO> list() {
        List<Role> roles = roleMapper.selectList(
                new LambdaQueryWrapper<Role>().orderByAsc(Role::getSort).orderByAsc(Role::getId));
        Map<Long, Long> counts = new LinkedHashMap<>();
        for (RoleCountRow r : userRoleMapper.countByRole()) {
            counts.put(r.getRoleId(), r.getCnt() == null ? 0L : r.getCnt());
        }
        List<RoleVO> out = new ArrayList<>(roles.size());
        for (Role r : roles) {
            out.add(toVO(r, counts.getOrDefault(r.getId(), 0L)));
        }
        return out;
    }

    /** 新建自定义角色（builtin 恒为 false）。 */
    @Audit(action = "role.create", targetType = "role")
    @Transactional
    public RoleVO create(RoleUpsertRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String name = normalizeName(req.getName(), true);
        if (roleMapper.selectCount(new LambdaQueryWrapper<Role>().eq(Role::getName, name)) > 0) {
            throw new IllegalArgumentException("角色名已存在: " + name);
        }
        List<String> perms = normalizePermissions(req.getPermissions());
        Role r = new Role();
        r.setName(name);
        r.setDescription(normalizeDesc(req.getDescription()));
        r.setPermissions(toJson(perms));
        r.setBuiltin(false);
        r.setSort(req.getSort() == null ? 0 : req.getSort());
        r.setCreatedAt(OffsetDateTime.now());
        r.setUpdatedAt(OffsetDateTime.now());
        roleMapper.insert(r);
        return toVO(r, 0L);
    }

    /**
     * 编辑角色（阶段34：<b>内置角色同样可自由编辑</b>）。
     *
     * <p>所有角色（含 {@code builtin=true} 的学生 / 教师 / 管理员）均可修改：名称、描述、
     * 排序、<b>授予权限点</b>、<b>排除权限点</b>。</p>
     *
     * <p><b>为什么可以放开内置限制而不锁死站点</b>：
     * <ul>
     *   <li>Owner（LDerzH / admin，{@code is_owner=true}）权限恒为全量，不受任何角色影响；</li>
     *   <li>{@link #PROTECTED_DENY} 仍在：排除列表不允许包含 role.manage / user.manage。</li>
     * </ul></p>
     *
     * <p>注意：内置角色的权限点不再与 {@code RolePermissions} 代码常量强绑；如需再次
     * 「按代码重置」内置角色，重跑 {@code schema-stage31-role.sql} / {@code schema-stage33-role-deny.sql}
     * 即可（其 {@code ON CONFLICT DO UPDATE} 会覆盖回代码预设值）。</p>
     */
    @Audit(action = "role.update", targetType = "role", idArg = 0)
    @Transactional
    public RoleVO update(Long id, RoleUpsertRequest req) {
        Role r = roleMapper.selectById(id);
        if (r == null) {
            throw new ResourceNotFoundException("角色不存在: id=" + id);
        }
        AuditContext.before(r);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        // 名称：任意角色均可改（保持唯一）
        if (req.getName() != null) {
            String name = normalizeName(req.getName(), true);
            if (!name.equals(r.getName()) && PROTECTED_ROLE_NAMES.contains(r.getName())) {
                throw new IllegalArgumentException("「" + r.getName() + "」为系统内置角色，不可改名");
            }
            if (!name.equals(r.getName())
                    && roleMapper.selectCount(new LambdaQueryWrapper<Role>().eq(Role::getName, name)) > 0) {
                throw new IllegalArgumentException("角色名已存在: " + name);
            }
            r.setName(name);
        }
        if (req.getDescription() != null) {
            r.setDescription(normalizeDesc(req.getDescription()));
        }
        // 权限点：任意角色均可改（阶段34 放开内置限制；阶段50：排除权限已废除）
        if (req.getPermissions() != null) {
            r.setPermissions(toJson(normalizePermissions(req.getPermissions())));
        }
        if (req.getSort() != null) {
            r.setSort(req.getSort());
        }
        r.setUpdatedAt(OffsetDateTime.now());
        roleMapper.updateById(r);
        // 改的是「游客」角色 → 立即失效游客权限缓存，做到改完即生效
        if (GuestRoleProvider.GUEST_ROLE_NAME.equals(r.getName())) {
            guestRoleProvider.invalidate();
        }
        return toVO(r, countUsers(id));
    }

    /**
     * 删除角色（阶段34：<b>内置角色同样允许删除</b>）。
     *
     * <p>删除会清理 {@code user_role} 关联；被删角色上的用户随后<b>不再拥有任何权限</b>（阶段48：
     * 档位回退已废除，无角色 = 无权限）。返回受影响（被解除关联）的用户数，供前端展示提示。</p>
     */
    @Audit(action = "role.delete", targetType = "role", idArg = 0)
    @Transactional
    public long delete(Long id) {
        Role r = roleMapper.selectById(id);
        if (r == null) {
            throw new ResourceNotFoundException("角色不存在: id=" + id);
        }
        if (PROTECTED_ROLE_NAMES.contains(r.getName())) {
            throw new IllegalArgumentException("「" + r.getName() + "」为系统内置角色，不可删除");
        }
        AuditContext.before(r);
        long affected = countUsers(id);
        userRoleMapper.delete(new LambdaQueryWrapper<UserRole>().eq(UserRole::getRoleId, id));
        roleMapper.deleteById(id);
        return affected;
    }

    /** 权限点目录（分组 + 中文名），供前端勾选渲染。 */
    public List<PermCatalog.PermGroup> permissionCatalog() {
        return PermCatalog.groups();
    }

    // ==================================================================
    // 用户 ↔ 角色（委托 UserRoleService）
    // ==================================================================

    /** 某用户的角色列表。 */
    public UserRolesVO getUserRoles(Long userId) {
        return userRoleService.getUserRoles(userId);
    }

    /** 全量覆盖某用户的角色（roleIds 为 null → 视为空列表）。 */
    public UserRolesVO setUserRoles(Long userId, RoleAssignRequest req) {
        return userRoleService.setUserRoles(userId, req);
    }

    /**
     * 批量设置用户角色（阶段42）：追加（append）/ 覆盖（replace）。
     *
     * <p>权限点 {@link PermKeys#USER_MANAGE}（非管理员 → 403）。</p>
     *
     * <p><b>安全底线</b>：站点所有者（{@code is_owner=true}，LDerzH / admin）一律<b>跳过</b>、
     * 绝不改动其角色，并在返回 {@code skipped} 中明确标注（不静默）。</p>
     *
     * @param req 请求体（userIds / roleIds / mode）
     * @return 统计 + 逐人明细 + 跳过清单
     */
    public BatchRolesResultVO batchSetRoles(BatchRolesRequest req) {
        return userRoleService.batchSetRoles(req);
    }

    /**
     * 按角色名查找角色 id（找不到或名称为空返回 {@code null}）。
     *
     * <p>供「管理员单个添加用户」等需要自动挂内置「学生」角色的场景复用。</p>
     */
    public Long findRoleIdByName(String name) {
        return userRoleService.findRoleIdByName(name);
    }

    /**
     * 给用户挂角色（幂等：{@code ON CONFLICT DO NOTHING}）。
     *
     * @param userId 用户 id
     * @param roleId 角色 id（null 则忽略）
     */
    public void assignRole(Long userId, Long roleId) {
        userRoleService.assignRole(userId, roleId);
    }

    /**
     * 某角色绑定的全部用户 id（供名册「角色筛选」按真实角色过滤）。
     *
     * <p>roleId 为空 → 空列表；无用户挂该角色 → 空列表（调用方据此返回空页）。</p>
     */
    public List<Long> userIdsOfRole(Long roleId) {
        return userRoleService.userIdsOfRole(roleId);
    }

    /** 全部教师/管理员（持身份标识点）用户 id 集合（阶段55），供真名裁剪判定。 */
    public Set<Long> staffUserIds() {
        return userRoleService.staffUserIds();
    }

    /** 批量取多个用户的角色（供学生名册列表，避免 N+1）。 */
    public Map<Long, List<RoleBriefVO>> rolesByUsers(List<Long> userIds) {
        return userRoleService.rolesByUsers(userIds);
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private long countUsers(Long roleId) {
        return userRoleMapper.selectCount(
                new LambdaQueryWrapper<UserRole>().eq(UserRole::getRoleId, roleId));
    }

    private RoleVO toVO(Role r, Long userCount) {
        RoleVO vo = new RoleVO();
        vo.setId(r.getId());
        vo.setName(r.getName());
        vo.setDescription(r.getDescription());
        List<String> perms = parsePermissions(r.getPermissions());
        vo.setPermissions(perms);
        vo.setPermissionCount(perms.size());
        vo.setUserCount(userCount);
        vo.setBuiltin(Boolean.TRUE.equals(r.getBuiltin()));
        vo.setSort(r.getSort());
        vo.setCreatedAt(r.getCreatedAt());
        vo.setUpdatedAt(r.getUpdatedAt());
        return vo;
    }

    /** 解析权限点 JSON 数组；异常/空 → 空列表。 */
    private List<String> parsePermissions(String json) {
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

    private String toJson(List<String> perms) {
        try {
            return objectMapper.writeValueAsString(perms);
        } catch (Exception e) {
            throw new IllegalArgumentException("权限点序列化失败");
        }
    }

    /** 校验 + 去重 + 按目录顺序归一化权限点。 */
    private List<String> normalizePermissions(List<String> raw) {
        if (raw == null) {
            return new ArrayList<>();
        }
        Set<String> valid = PermCatalog.allKeys();
        // 目录顺序（LinkedHashSet 迭代顺序）
        Set<String> chosen = new LinkedHashSet<>();
        for (String p : raw) {
            if (p == null || p.isBlank()) {
                continue;
            }
            String k = p.trim();
            if (!valid.contains(k)) {
                throw new IllegalArgumentException("未知权限点: " + k);
            }
            chosen.add(k);
        }
        List<String> ordered = new ArrayList<>();
        for (String key : valid) {
            if (chosen.contains(key)) {
                ordered.add(key);
            }
        }
        return ordered;
    }

    private String normalizeName(String name, boolean required) {
        String v = name == null ? "" : name.trim();
        if (v.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("角色名不能为空");
            }
            return null;
        }
        if (v.length() > MAX_NAME_LEN) {
            throw new IllegalArgumentException("角色名不能超过 " + MAX_NAME_LEN + " 个字符");
        }
        return v;
    }

    private String normalizeDesc(String desc) {
        if (desc == null) {
            return null;
        }
        String v = desc.trim();
        if (v.isEmpty()) {
            return null;
        }
        if (v.length() > MAX_DESC_LEN) {
            throw new IllegalArgumentException("描述不能超过 " + MAX_DESC_LEN + " 个字符");
        }
        return v;
    }
}
