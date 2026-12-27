package com.ojtime.web.admin;

import com.ojtime.web.auth.CurrentUser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.admin.dto.AdminUserPageVO;
import com.ojtime.web.admin.dto.AdminUserCreateRequest;
import com.ojtime.web.admin.dto.AdminUserUpdateRequest;
import com.ojtime.web.admin.dto.AdminUserVO;
import com.ojtime.web.admin.dto.BatchGradeItemVO;
import com.ojtime.web.admin.dto.BatchGradeResultVO;
import com.ojtime.web.admin.dto.ResetPasswordRequest;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AccountValidator;
import com.ojtime.web.auth.PasswordPolicy;
import com.ojtime.web.auth.dto.RenameUsernameRequest;
import com.ojtime.web.auth.UserStatusCache;
import com.ojtime.web.auth.perm.OwnerRegistry;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.campus.CampusService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.admin.dto.AdminUserDetailVO;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.coin.entity.CheckinRecord;
import com.ojtime.web.coin.mapper.CheckinRecordMapper;
import com.ojtime.web.ai.mapper.AiCreditBalanceMapper;
import com.ojtime.web.badge.entity.UserBadge;
import com.ojtime.web.badge.mapper.UserBadgeMapper;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.realname.RealnameService;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.role.dto.RoleBriefVO;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 学生名册服务（阶段25：年级分组 + 实名）。
 *
 * <p>权限点：读（列表 / 年级）需 {@link PermKeys#USER_VIEW}；写（修改 / 批量设年级）需 {@link PermKeys#USER_MANAGE}
 * （阶段33 起把名册拆成 view/manage 两级；管理员两者均具备，行为不变）。</p>
 *
 * <p>写操作只动 {@code realname / grade / grade_id / status}（阶段97 起年级以 {@code grade_id} 为准，
 * 同步回写年级名文本 {@code grade}），绝不动密码与权限。</p>
 */
@Service
public class AdminUserService {

    /** 单页最大条数。 */
    private static final int MAX_PAGE_SIZE = 100;
    /** 单次批量设年级上限。 */
    private static final int MAX_BATCH = 500;
    /** 年级最大长度（对齐 DB VARCHAR(16)）。 */
    private static final int MAX_GRADE_LEN = 16;
    /** 实名最大长度。 */
    private static final int MAX_REALNAME_LEN = 64;
    /** 文化课班级最大长度（对齐 DB VARCHAR(32)）。 */
    private static final int MAX_CULTURE_CLASS_LEN = 32;

    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final CampusService campusService;
    private final UserMapper userMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final RoleService roleService;
    private final PasswordEncoder passwordEncoder;
    private final UserStatusCache userStatusCache;
    private final RealnameService realnameService;
    private final GradeService gradeService;
    private final ClazzService clazzService;
    private final RecordMapper recordMapper;
    private final CheckinRecordMapper checkinRecordMapper;
    private final AiCreditBalanceMapper aiCreditBalanceMapper;
    private final UserBadgeMapper userBadgeMapper;

    public AdminUserService(UserMapper userMapper,
                            ClazzMapper clazzMapper,
                            ClazzMemberMapper clazzMemberMapper,
                            RoleService roleService,
                            PasswordEncoder passwordEncoder,
                            UserStatusCache userStatusCache,
                            RealnameService realnameService,
                            GradeService gradeService,
                            ClazzService clazzService,
                            RecordMapper recordMapper,
                            CheckinRecordMapper checkinRecordMapper,
                            AiCreditBalanceMapper aiCreditBalanceMapper,
                            UserBadgeMapper userBadgeMapper,
                            com.ojtime.web.clazz.CampusScope campusScope,
                            CampusService campusService) {
        this.campusScope = campusScope;
        this.campusService = campusService;
        this.userMapper = userMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.roleService = roleService;
        this.passwordEncoder = passwordEncoder;
        this.userStatusCache = userStatusCache;
        this.realnameService = realnameService;
        this.gradeService = gradeService;
        this.clazzService = clazzService;
        this.recordMapper = recordMapper;
        this.checkinRecordMapper = checkinRecordMapper;
        this.aiCreditBalanceMapper = aiCreditBalanceMapper;
        this.userBadgeMapper = userBadgeMapper;
    }

    // ------------------------------------------------------------------
    // 列表（分页 / 搜索 / 筛选）
    // ------------------------------------------------------------------

    public AdminUserPageVO list(long page, long size, String keyword,
                                String grade, Long gradeId, Long clazzId, String role, Long roleId,
                                Boolean unverified, Long campusId) {
        CurrentUser listCu = PermissionService.require(PermKeys.USER_VIEW, "无权限查看用户名册");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<>();
        // 多校区改造 R6d：校区级名册只看本校区用户（校级 user.view.school 看全部）
        if (campusScope.needsCampusFilter(listCu, PermKeys.USER_VIEW_SCHOOL)) {
            Long own = campusScope.campusIdOf(listCu);
            if (own != null) {
                qw.eq(User::getCampusId, own);
            }
        } else if (campusId != null) {
            // 多校区 R7：名册按校区筛选（校级 user.view.school 可任选）
            qw.eq(User::getCampusId, campusId);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> {
                w.apply("lower(username) LIKE lower({0})", "%" + kw + "%")
                        .or().apply("lower(realname) LIKE lower({0})", "%" + kw + "%")
                        .or().apply("lower(culture_class) LIKE lower({0})", "%" + kw + "%");
                // 纯数字时额外按用户 id 精确匹配
                if (kw.matches("\\d+")) {
                    try {
                        w.or().eq(User::getId, Long.parseLong(kw));
                    } catch (NumberFormatException ignored) {
                        // 超出 Long 范围的数字仍可作为用户名或实名搜索。
                    }
                }
            });
        }
        // 年级筛选（阶段97）：优先 gradeId（年级字典 id）；
        // 仅在 gradeId 为空时才回退旧文本参数 grade（按启用年级字典名解析成 id）；
        // 解析不到再退化为旧的文本精确匹配（users.grade 已停用，通常为空）。
        Long effectiveGradeId = gradeId;
        if (effectiveGradeId == null && grade != null && !grade.isBlank()) {
            String gradeName = grade.trim();
            effectiveGradeId = gradeService.findEnabledIdByName(gradeName);
            if (effectiveGradeId == null) {
                qw.eq(User::getGrade, gradeName);
            }
        }
        if (effectiveGradeId != null) {
            qw.eq(User::getGradeId, effectiveGradeId);
        }
        if (Boolean.TRUE.equals(unverified)) {
            // 未实名：realname 为 NULL 或空串
            qw.and(w -> w.isNull(User::getRealname).or().eq(User::getRealname, ""));
        }
        // 角色筛选（阶段39）：优先按真实角色 id（roleId）过滤；未指定时回退旧档位语义（role）。
        if (roleId != null) {
            List<Long> roleUserIds = roleService.userIdsOfRole(roleId);
            if (roleUserIds.isEmpty()) {
                // 无用户挂该角色 → 空页（含不存在的 roleId）
                return emptyPage(p, s);
            }
            qw.in(User::getId, roleUserIds);
        } else {
            applyRoleFilter(qw, role);
        }
        if (clazzId != null) {
            List<Long> userIds = memberUserIds(clazzId);
            if (userIds.isEmpty()) {
                return emptyPage(p, s);
            }
            qw.in(User::getId, userIds);
        }
        qw.orderByAsc(User::getId);

        Page<User> result = userMapper.selectPage(new Page<>(p, s), qw);

        AdminUserPageVO vo = new AdminUserPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());

        List<User> records = result.getRecords();
        Map<Long, List<Long>> clazzIdsByUser = loadClazzIds(records);
        Map<Long, String> clazzNameById = loadClazzNames(clazzIdsByUser.values());
        Map<Long, List<RoleBriefVO>> rolesByUser = loadRoles(records);
        // 多校区 R7：校区名缓存（避免逐行查库）
        Map<Long, String> campusNameCache = new LinkedHashMap<>();
        // 阶段96：一次性取「教师/管理员身份」用户集合，供名册判断班级可否编辑
        Set<Long> staffIds = roleService.staffUserIds();

        for (User u : records) {
            AdminUserVO item = toVO(u, campusNameCache);
            item.setRoles(rolesByUser.getOrDefault(u.getId(), new ArrayList<>()));
            item.setIsStaff(staffIds.contains(u.getId()));
            item.setIsTeacher(roleService.isTeacherIdentity(u.getId()));
            Set<Long> memberships = Set.copyOf(clazzIdsByUser.getOrDefault(u.getId(), List.of()));
            clazzNameById.forEach((cid, name) -> {
                if (memberships.contains(cid) && name != null) {
                    item.getClazzIds().add(cid);
                    item.getClazzNames().add(name);
                }
            });
            vo.getItems().add(item);
        }
        return vo;
    }

    /**
     * 年级取值列表（阶段97：改为返回年级字典的<b>启用项名称</b>，升序）。
     *
     * <p>历史实现为 {@code users.grade} 文本去重（{@code distinctGrades()}），但该列已停用且全空，
     * 返回值恒为空 → 「批量设年级」下拉无内容。现改取 {@code gradeService.listEnabled()} 的名称列表，
     * 保持 {@code List<String>} 形状向后兼容；「批量设年级」按这些名称匹配字典并回写 {@code grade_id}。</p>
     */
    public List<String> grades() {
        PermissionService.require(PermKeys.USER_VIEW, "无权限查看用户名册");
        List<String> names = new ArrayList<>();
        for (com.ojtime.web.grade.dto.GradeVO g : gradeService.listEnabled()) {
            names.add(g.getName());
        }
        return names;
    }

    // ------------------------------------------------------------------
    // 更新单个用户（realname / grade / status）
    // ------------------------------------------------------------------

    @Audit(action = "user.update", targetType = "user", idArg = 0)
    @Transactional
    public AdminUserVO update(Long id, AdminUserUpdateRequest req) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_MANAGE, "无权限管理用户");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        User user = requireScopedUser(id, actor, PermKeys.USER_MANAGE_SCHOOL);
        AuditContext.before(user);

        LambdaUpdateWrapper<User> uw = new LambdaUpdateWrapper<>();
        uw.eq(User::getId, id);
        boolean any = false;

        // 多校区 R7：改校区（null = 不改；>0 = 改到目标校区，须存在且启用；
        // 跨校区需校级 user.manage.school，校区级管理员只能在本校区内调整）。
        boolean campusChanged = false;
        Long effectiveCampusId = user.getCampusId();
        if (req.getCampusId() != null) {
            Long targetCampusId = campusService.requireEnabledId(req.getCampusId());
            if (!java.util.Objects.equals(user.getCampusId(), targetCampusId)) {
                campusScope.resolveForWrite(actor, targetCampusId, PermKeys.USER_MANAGE_SCHOOL);
                // 站长口径（2026-12-26）：名下带班的老师也允许直接改校区，不做拦截
                // （其名下教学班仍留在原校区，需到「年级班级」自行转交）。
                uw.set(User::getCampusId, targetCampusId);
                any = true;
                campusChanged = true;
                effectiveCampusId = targetCampusId;
            }
        }
        // 改校区时是否连带清空年级 / 班级（默认清空；clearPlacement=false 则保留并校验同校区）
        boolean clearPlacement = req.getClearPlacement() == null || req.getClearPlacement();

        if (req.getRealname() != null) {
            String realname = normalize(req.getRealname(), MAX_REALNAME_LEN, "实名");
            uw.set(User::getRealname, realname);
            any = true;
        }
        if (req.getCultureClass() != null) {
            String cultureClass = normalizeCultureClass(req.getCultureClass());
            uw.set(User::getCultureClass, cultureClass);
            any = true;
        }
        // 年级（阶段97）：优先 gradeId（字典 id；三态 null=不改 / 0=清空 / >0=设置，须存在且启用），
        // 同步回写年级名文本 users.grade（保持冗余一致，兼容旧读法）；
        // 仅当 gradeId 为 null 时才回退旧文本参数 grade（按启用字典名解析成 id 一并回写）。
        // 阶段98：记录年级是否「确实发生变化」，用于改年级自动清班（仅变了才清）。
        Long oldGradeId = user.getGradeId();
        boolean gradeChanged = false;
        if (req.getGradeId() != null) {
            Long newGradeId;
            if (req.getGradeId() == 0L) {
                newGradeId = null;
                uw.set(User::getGradeId, null);
                uw.set(User::getGrade, null);
            } else {
                Long gid = gradeService.requireEnabledId(req.getGradeId());
                if (!java.util.Objects.equals(effectiveCampusId, gradeService.campusIdOf(gid))) {
                    throw new IllegalArgumentException("所选年级与用户校区不一致");
                }
                newGradeId = gid;
                uw.set(User::getGradeId, gid);
                uw.set(User::getGrade, gradeService.nameOf(gid));
            }
            gradeChanged = !java.util.Objects.equals(oldGradeId, newGradeId);
            any = true;
        } else if (req.getGrade() != null) {
            String gradeName = normalize(req.getGrade(), MAX_GRADE_LEN, "年级");
            Long gid = gradeService.findEnabledIdByName(gradeName, effectiveCampusId);
            uw.set(User::getGrade, gradeName);
            uw.set(User::getGradeId, gid);
            gradeChanged = !java.util.Objects.equals(oldGradeId, gid);
            any = true;
        } else if (campusChanged && clearPlacement) {
            // 多校区 R7：改校区且选择清空 → 一并清掉原校区的年级
            if (oldGradeId != null || user.getGrade() != null) {
                uw.set(User::getGradeId, null);
                uw.set(User::getGrade, null);
                any = true;
                gradeChanged = oldGradeId != null;
            }
        }
        if (req.getStatus() != null) {
            int status = req.getStatus();
            if (status != 0 && status != 1) {
                throw new IllegalArgumentException("状态只能为 0（正常）或 1（禁用）");
            }
            // 受保护账号（站点所有者 / 系统账号）：不可被禁用（等同降权）
            if (status == 1 && roleService.isProtectedUser(user)) {
                throw new IllegalArgumentException("受保护账号（站点所有者/系统账号）不可被禁用");
            }
            uw.set(User::getStatus, status);
            any = true;
        }

        boolean isStaffUser = roleService.staffUserIds().contains(id) || roleService.isProtectedUser(user);
        // 多校区 R7：选了「不清空年级 / 班级」→ 原年级与所在班必须都属于目标校区，否则拒绝（避免跨校区脏数据）
        if (campusChanged && !clearPlacement && req.getGradeId() == null && req.getGrade() == null
                && !isStaffUser && oldGradeId != null
                && !java.util.Objects.equals(gradeService.campusIdOf(oldGradeId), effectiveCampusId)) {
            throw new IllegalArgumentException("该用户的原年级不属于目标校区，请勾选「同时清空年级/班级」，"
                    + "或把年级改为目标校区的年级");
        }
        if (campusChanged && !clearPlacement && req.getClazzId() == null && !isStaffUser) {
            List<Long> keptClazzIds = clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                            .eq(ClazzMember::getUserId, id))
                    .stream().map(ClazzMember::getClazzId).toList();
            if (!keptClazzIds.isEmpty()) {
                Long foreign = clazzMapper.selectCount(new LambdaQueryWrapper<Clazz>()
                        .in(Clazz::getId, keptClazzIds)
                        .ne(Clazz::getCampusId, effectiveCampusId));
                if (foreign != null && foreign > 0) {
                    throw new IllegalArgumentException("该用户所在的班级不属于目标校区，请勾选「同时清空年级/班级」，"
                            + "或改为目标校区的班级");
                }
            }
        }
        // 班级调整（阶段96）：null=不改；0=清空；>0=改到该班。仅学生可改。
        if (req.getClazzId() != null) {
            if (isStaffUser) {
                throw new IllegalArgumentException("教师/管理员的班级请在「年级班级」中管理，名册内不可修改");
            }
            Long targetClazzId = req.getClazzId() == 0L ? null : req.getClazzId();
            clazzService.reassignStudentClazz(id, targetClazzId);
        } else if (!isStaffUser && (gradeChanged || (campusChanged && clearPlacement))) {
            // 阶段98：改年级（且年级确实变化）→ 自动清空该学生的班级（移出所有班）。
            // 多校区 R7：改校区且选择清空 → 一并清班（班属于原校区）。
            // 只对学生生效：教师/管理员（持 teacher/admin 身份）不受影响，其班级请在「年级班级」中管理。
            clazzService.reassignStudentClazz(id, null);
        }

        if (any) {
            userMapper.update(null, uw);
            // 阶段41：状态变了 → 主动失效该用户的启用状态缓存，禁用/解禁立即生效（无需等 60s TTL）
            if (req.getStatus() != null) {
                userStatusCache.evict(id);
            }
        }

        // 回读最新值，保证返回体准确
        User fresh = userMapper.selectById(id);
        AdminUserVO vo = toVO(fresh == null ? user : fresh);
        vo.setRoles(roleService.getUserRoles(id).getRoles());
        vo.setIsStaff(roleService.staffUserIds().contains(id));
        vo.setIsTeacher(roleService.isTeacherIdentity(id));
        // 班级回读（改班后前端需就地刷新班级列）
        List<Long> clazzIds = clazzService.memberClazzIds(id);
        Map<Long, String> clazzNameById = loadClazzNames(List.of(clazzIds));
        clazzNameById.forEach((cid, name) -> {
            if (name != null) {
                vo.getClazzIds().add(cid);
                vo.getClazzNames().add(name);
            }
        });
        return vo;
    }

    // ------------------------------------------------------------------
    // 重置他人密码（管理员）
    // ------------------------------------------------------------------

    /**
     * 管理员重置指定用户密码（无需原密码）。
     *
     * <p>权限点：{@link PermKeys#USER_MANAGE}（非管理员 → 403）。</p>
     * <p><b>站点所有者保护</b>：目标用户为站点所有者（{@code is_owner=true}，如 LDerzH / admin）
     * 时拒绝，理由：所有者账号不可被他人重置密码（映射 400）。</p>
     * <p>写库：{@code password_hash}=BCrypt(newPassword)、{@code hash_type='bcrypt'}、{@code password_salt=NULL}。</p>
     */
    @Audit(action = "user.password.reset", targetType = "user", idArg = 0)
    @Transactional
    public void resetPassword(Long id, ResetPasswordRequest req) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_MANAGE, "无权限管理用户");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String newPassword = PasswordPolicy.validate(req.getNewPassword());
        User user = requireScopedUser(id, actor, PermKeys.USER_MANAGE_SCHOOL);
        AuditContext.targetId(user.getUsername());
        AuditContext.targetName(user.getUsername());
        AuditContext.put("password", "[已修改]");
        // 受保护账号（站点所有者 / 系统账号）：不可被他人重置密码
        if (roleService.isProtectedUser(user)) {
            throw new IllegalArgumentException("受保护账号（站点所有者/系统账号）不可被他人重置密码");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, id)
                .set(User::getPasswordHash, passwordEncoder.encode(newPassword))
                .set(User::getHashType, "bcrypt")
                .set(User::getPasswordSalt, null));
    }

    // ------------------------------------------------------------------
    // 修改用户名（管理员，阶段145）
    // ------------------------------------------------------------------

    /**
     * 管理员修改指定用户的用户名（无需用户自助，无哇点 / 无冷却）。
     *
     * <p>权限点：{@link PermKeys#USER_MANAGE}（非管理员 → 403）。</p>
     * <p><b>管理员特权</b>：不扣哇点、不消耗被改用户的「终身首次免费」机会、不受 7 天冷却限制；
     * 但仍做<b>格式</b>（{@link AccountValidator#validateUsername}）、
     * <b>禁用名</b>（{@link AccountValidator#isReservedUsername}）与<b>唯一性</b>校验。</p>
     * <p>写库：仅改 {@code username}（不动 rename_count / last_rename_at）。写入审计 {@code admin.username.change}。</p>
     */
    @Audit(action = "admin.username.change", targetType = "user", idArg = 0)
    @Transactional
    public AdminUserVO rename(Long id, RenameUsernameRequest req) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_MANAGE, "无权限管理用户");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String newUsername = AccountValidator.validateUsername(req.getNewUsername());
        if (AccountValidator.isReservedUsername(newUsername)) {
            throw new IllegalArgumentException("该用户名为系统保留名，不可使用");
        }
        User user = requireScopedUser(id, actor, PermKeys.USER_MANAGE_SCHOOL);
        // 受保护账号保护（145/194，保守策略）：所有者/系统账号身份按用户名（OwnerRegistry）登记，
        // 改名会导致数据重导时丢失身份标记，故禁止改名。
        if (roleService.isProtectedUser(user)) {
            throw new IllegalArgumentException("受保护账号（站点所有者/系统账号）不可修改用户名");
        }
        AuditContext.before(user);
        AuditContext.targetId(user.getUsername());
        AuditContext.targetName(user.getUsername());
        AuditContext.put("newUsername", newUsername);
        if (newUsername.equalsIgnoreCase(user.getUsername())) {
            throw new IllegalArgumentException("新用户名与该用户当前用户名相同");
        }
        // 唯一性（排除自己）
        User existing = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, newUsername));
        if (existing != null && !existing.getId().equals(id)) {
            throw new IllegalArgumentException("用户名已存在");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, id)
                .set(User::getUsername, newUsername));

        User fresh = userMapper.selectById(id);
        AdminUserVO vo = toVO(fresh == null ? user : fresh);
        vo.setRoles(roleService.getUserRoles(id).getRoles());
        vo.setIsStaff(roleService.staffUserIds().contains(id));
        vo.setIsTeacher(roleService.isTeacherIdentity(id));
        return vo;
    }

    // ------------------------------------------------------------------
    // 批量设置年级
    // ------------------------------------------------------------------

    @Audit(action = "user.grade.batch", targetType = "user")
    @Transactional
    public BatchGradeResultVO batchGrade(List<String> usernames, String grade) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_MANAGE, "无权限管理用户");
        if (usernames == null || usernames.isEmpty()) {
            throw new IllegalArgumentException("usernames 不能为空");
        }
        if (usernames.size() > MAX_BATCH) {
            throw new IllegalArgumentException("单次批量上限为 " + MAX_BATCH + " 个用户名");
        }
        String g = normalize(grade, MAX_GRADE_LEN, "年级");
        if (g == null) {
            throw new IllegalArgumentException("年级不能为空");
        }

        BatchGradeResultVO vo = new BatchGradeResultVO();
        vo.setGrade(g);

        Set<String> seen = new LinkedHashSet<>();
        for (String raw : usernames) {
            String username = raw == null ? "" : raw.trim();
            if (username.isEmpty() || !seen.add(username)) {
                continue;
            }
            BatchGradeItemVO item = new BatchGradeItemVO();
            item.setUsername(username);

            List<User> found = userMapper.selectList(
                    new LambdaQueryWrapper<User>().eq(User::getUsername, username).last("LIMIT 1"));
            if (found.isEmpty() || !campusScope.withinCampus(actor, found.getFirst().getCampusId(), PermKeys.USER_MANAGE_SCHOOL)) {
                item.setOk(false);
                item.setMessage("用户不存在");
                vo.setNotFound(vo.getNotFound() + 1);
            } else {
                // 阶段97：按名称匹配启用年级字典取 id，同步回写 grade_id（否则改了年级却筛不出来）
                Long gid = gradeService.findEnabledIdByName(g, found.getFirst().getCampusId());
                userMapper.update(null, new LambdaUpdateWrapper<User>()
                        .eq(User::getId, found.get(0).getId())
                        .set(User::getGrade, g)
                        .set(User::getGradeId, gid));
                item.setOk(true);
                item.setMessage("已设为「" + g + "」");
                vo.setUpdated(vo.getUpdated() + 1);
            }
            vo.getResults().add(item);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 单个添加用户（管理员，阶段38）
    // ------------------------------------------------------------------

    /**
     * 管理员新建单个用户（前端填表，不走 CSV）。
     *
     * <p>字段规则与<b>公开注册完全一致</b>（复用 {@link AccountValidator}）：用户名必填+
     * 格式；邮箱必填+格式+唯一（大小写不敏感，落库 trim+小写）；密码走 {@link PasswordPolicy}，
     * 留空则用默认密码 {@code 123456}。</p>
     *
     * <p>落库：BCrypt（{@code hash_type='bcrypt'}、{@code password_salt=NULL}）、
     * {@code permission=0}（学生）、{@code status=0}；<b>初始角色与实名状态统一走
     * {@link RealnameService#assignInitialRealname}</b>（阶段50：{@code realname} 非空且 {@code grade}
     * 匹配年级字典 → 已实名 + 挂「通过」角色；否则未实名 + 挂「未实名组」角色；匹配不上的 grade/clazz 忽略）；
     * Owner 保持（按 username 置 {@code is_owner}）。<b>不加幂等</b>：用户名/邮箱冲突直接 400。</p>
     */
    @Audit(action = "user.create", targetType = "user")
    @Transactional
    public AdminUserVO create(AdminUserCreateRequest req) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_MANAGE, "无权限添加用户");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        // 用户名 / 邮箱规则与注册共用同一套逻辑（AccountValidator）
        String username = AccountValidator.validateUsername(req.getUsername());
        String email = AccountValidator.validateEmail(req.getEmail());
        // 密码：留空 → 默认密码；否则同 PasswordPolicy（与注册/改密/重置一致）
        String rawPassword = req.getPassword() == null ? "" : req.getPassword();
        String password = rawPassword.isEmpty()
                ? UserImportService.DEFAULT_PASSWORD
                : PasswordPolicy.validate(rawPassword);

        // 唯一性校验（用户名精确；邮箱大小写不敏感）
        if (userMapper.countByUsername(username) > 0) {
            throw new IllegalArgumentException("用户名已存在: " + username);
        }
        if (userMapper.countByEmailIgnoreCase(email) > 0) {
            throw new IllegalArgumentException("该邮箱已被注册");
        }

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setHashType("bcrypt");
        user.setPasswordSalt(null);
        user.setEmail(email);
        user.setRealname(normalize(req.getRealname(), MAX_REALNAME_LEN, "实名"));
        // 年级 / 班级：需匹配年级字典 / 教学班；匹配不上则忽略该字段（当空）
        Long campusId = campusScope.resolve(actor, req.getCampusId(), PermKeys.USER_MANAGE_SCHOOL);
        if (campusId == null) {
            campusId = campusScope.campusIdOf(actor);
        }
        if (campusId == null && (req.getGrade() != null || req.getClazz() != null)) {
            throw new IllegalArgumentException("填写年级或班级时请选择校区");
        }
        Long gradeId = gradeService.findEnabledIdByName(req.getGrade(), campusId);
        Long clazzId = gradeId == null ? null : clazzService.findIdByName(req.getClazz(), campusId, gradeId);
        user.setCampusId(campusId);
        user.setGrade(gradeId != null ? normalize(req.getGrade(), MAX_GRADE_LEN, "年级") : null);
        user.setPermission(0);
        user.setStatus(0);
        // 身份保持：按 username 置 is_owner（LDerzH）/ is_system（admin）
        user.setCultureClass(normalizeCultureClass(req.getCultureClass()));
        user.setIsOwner(OwnerRegistry.isOwnerUsername(username));
        user.setIsSystem(OwnerRegistry.isSystemUsername(username));
        try {
            userMapper.insert(user);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发下唯一索引兜底
            throw new IllegalArgumentException("用户名或邮箱已存在");
        }

        // 初始实名状态 + 角色 + 班级成员（阶段50：统一入口，不再硬编码挂内置「学生」）
        realnameService.assignInitialRealname(user.getId(), user.getRealname(), gradeId, clazzId);

        User fresh = userMapper.selectById(user.getId());
        AdminUserVO vo = toVO(fresh == null ? user : fresh);
        vo.setRoles(roleService.getUserRoles(user.getId()).getRoles());
        vo.setIsStaff(roleService.staffUserIds().contains(user.getId()));
        vo.setIsTeacher(roleService.isTeacherIdentity(user.getId()));
        return vo;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /**
     * 兼容筛选（role=student/teacher/admin）：阶段48 起改为按<b>真实角色</b>过滤。
     *
     * <p>旧实现按 {@code users.permission} 档位比较（学生/教师/管理员）；档位体系已废除，
     * 现改为「用户是否挂了对应的内置角色（学生/教师/管理员）」。对迁移后的存量用户，
     * 与旧档位语义逐人一致（迁移脚本 {@code schema-stage48-drop-permission-tier.sql}
     * 按档位补挂内置角色）；阶段39 起 UI 已改用真实 roleId。</p>
     */
    private void applyRoleFilter(LambdaQueryWrapper<User> qw, String role) {
        if (role == null || role.isBlank()) {
            return;
        }
        String roleName = switch (role.trim().toLowerCase()) {
            case "student" -> "学生";
            case "teacher" -> "教师";
            case "admin" -> "管理员";
            default -> throw new IllegalArgumentException("role 取值非法（student/teacher/admin）: " + role);
        };
        // 角色名来自上方白名单 switch（枚举字面量），无 SQL 注入风险
        qw.inSql(User::getId,
                "SELECT ur.user_id FROM user_role ur JOIN role r ON r.id = ur.role_id WHERE r.name = '" + roleName + "'");
    }

    private List<Long> memberUserIds(Long clazzId) {
        List<ClazzMember> list = clazzMemberMapper.selectList(
                new LambdaQueryWrapper<ClazzMember>().eq(ClazzMember::getClazzId, clazzId));
        List<Long> ids = new ArrayList<>();
        for (ClazzMember m : list) {
            ids.add(m.getUserId());
        }
        return ids;
    }

    private Map<Long, List<Long>> loadClazzIds(List<User> records) {
        Map<Long, List<Long>> map = new LinkedHashMap<>();
        if (records.isEmpty()) {
            return map;
        }
        List<Long> ids = new ArrayList<>();
        for (User u : records) {
            ids.add(u.getId());
        }
        List<ClazzMember> memberships = clazzMemberMapper.selectList(
                new LambdaQueryWrapper<ClazzMember>().in(ClazzMember::getUserId, ids));
        for (ClazzMember m : memberships) {
            map.computeIfAbsent(m.getUserId(), k -> new ArrayList<>()).add(m.getClazzId());
        }
        return map;
    }

    /** 批量取班级名（仅未删除的班；一次性 IN 查询，避免 N+1）。 */
    private Map<Long, String> loadClazzNames(Iterable<List<Long>> idLists) {
        Set<Long> ids = new LinkedHashSet<>();
        for (List<Long> l : idLists) {
            ids.addAll(l);
        }
        Map<Long, String> map = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (Clazz c : clazzMapper.selectInDisplayOrder(ids)) {
            if (!Boolean.TRUE.equals(c.getDeleted())) {
                map.put(c.getId(), c.getName());
            }
        }
        return map;
    }

    /** 批量取用户角色（避免 N+1）。 */
    private Map<Long, List<RoleBriefVO>> loadRoles(List<User> records) {
        if (records.isEmpty()) {
            return new LinkedHashMap<>();
        }
        List<Long> ids = new ArrayList<>();
        for (User u : records) {
            ids.add(u.getId());
        }
        return roleService.rolesByUsers(ids);
    }

    private AdminUserPageVO emptyPage(long p, long s) {
        AdminUserPageVO vo = new AdminUserPageVO();
        vo.setTotal(0);
        vo.setPage(p);
        vo.setSize(s);
        return vo;
    }

    private AdminUserVO toVO(User u) {
        return toVO(u, null);
    }

    /**
     * 多校区 R7：VO 附带校区（id + 名称；名称走缓存，避免列表 N+1）。
     *
     * @param campusNames 校区名缓存（可为 null，null 时每次查库）
     */
    private AdminUserVO toVO(User u, Map<Long, String> campusNames) {
        AdminUserVO vo = new AdminUserVO();
        vo.setCampusId(u.getCampusId());
        if (u.getCampusId() != null) {
            String campusName;
            if (campusNames == null) {
                campusName = campusService.nameOf(u.getCampusId());
            } else {
                campusName = campusNames.computeIfAbsent(u.getCampusId(), campusService::nameOf);
            }
            vo.setCampusName(campusName);
        }
        vo.setId(u.getId());
        vo.setUsername(u.getUsername());
        vo.setRealname(u.getRealname());
        vo.setCultureClass(u.getCultureClass());
        vo.setRealnameStatus(u.getRealnameStatus() == null ? 0 : u.getRealnameStatus());
        vo.setGrade(u.getGrade());
        vo.setGradeId(u.getGradeId());
        vo.setPermission(u.getPermission());
        vo.setIsOwner(roleService.isOwnerUser(u));
        vo.setIsSystem(roleService.isSystemUser(u));
        vo.setStatus(u.getStatus());
        vo.setCreatedAt(u.getCreatedAt());
        return vo;
    }

    private String normalizeCultureClass(String value) {
        if (value == null) return null;
        String trimmed = value.strip();
        if (trimmed.length() > MAX_CULTURE_CLASS_LEN || trimmed.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("文化课班级最多 " + MAX_CULTURE_CLASS_LEN + " 字，且不能包含控制字符");
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** trim + 长度校验；空白 → null（表示清空）。 */
    private String normalize(String value, int maxLen, String label) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.isEmpty()) {
            return null;
        }
        if (v.length() > maxLen) {
            throw new IllegalArgumentException(label + "长度不能超过 " + maxLen + " 个字符");
        }
        return v;
    }

    /**
     * 用户完整详情（管理端点击用户名弹窗只读展示）。
     */
    private User requireScopedUser(Long id, CurrentUser actor, String schoolPermission) {
        User user = userMapper.selectById(id);
        if (user == null || !campusScope.withinCampus(actor, user.getCampusId(), schoolPermission)) {
            throw new ResourceNotFoundException("用户不存在: id=" + id);
        }
        return user;
    }

    public AdminUserDetailVO detail(Long id) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_VIEW, "无权限查看用户详情");
        User u = requireScopedUser(id, actor, PermKeys.USER_VIEW_SCHOOL);
        AdminUserDetailVO vo = new AdminUserDetailVO();
        // 账号
        vo.setId(u.getId());
        vo.setUsername(u.getUsername());
        vo.setEmail(u.getEmail());
        vo.setStatus(u.getStatus() == null ? 0 : u.getStatus());
        vo.setCreatedAt(u.getCreatedAt() == null ? null : u.getCreatedAt().toString());
        vo.setLastLoginAt(u.getLastLoginAt() == null ? null : u.getLastLoginAt().toString());
        // 身份
        vo.setRealname(u.getRealname());
        int rs = u.getRealnameStatus() == null ? 0 : u.getRealnameStatus();
        vo.setRealnameStatus(rs);
        vo.setRealnameStatusLabel(switch (rs) {
            case 1 -> "待审核";
            case 2 -> "已通过";
            case 3 -> "已拒绝";
            default -> "未提交";
        });
        vo.setGrade(u.getGrade());
        vo.setGradeId(u.getGradeId());
        vo.setCultureClass(u.getCultureClass());
        List<Long> clazzIds = clazzService.memberClazzIds(id);
        if (!clazzIds.isEmpty()) {
            List<Clazz> clazzes = clazzMapper.selectInDisplayOrder(clazzIds);
            for (Clazz c : clazzes) {
                if (c != null && c.getName() != null) {
                    vo.getClazzNames().add(c.getName());
                }
            }
        }
        for (RoleBriefVO r : roleService.getUserRoles(id).getRoles()) {
            vo.getRoles().add(r.getName());
        }
        vo.setIsOwner(roleService.isOwnerUser(u));
        vo.setIsSystem(roleService.isSystemUser(u));
        vo.setIsTeacher(roleService.isTeacherIdentity(id));
        vo.setIsStaff(roleService.staffUserIds().contains(id));
        // 数据统计
        vo.setCoinBalance(u.getCoinBalance());
        vo.setCoinTotal(u.getCoinTotal());
        vo.setSubmitCount(recordMapper.selectCount(new LambdaQueryWrapper<Record>()
                .eq(Record::getUserId, id)));
        vo.setAcceptedCount(recordMapper.selectCount(new LambdaQueryWrapper<Record>()
                .eq(Record::getUserId, id).eq(Record::getStatus, "AC")));
        vo.setSolvedCount(recordMapper.countAcDistinctProblems(id));
        vo.setCheckinDays(checkinRecordMapper.selectCount(new LambdaQueryWrapper<CheckinRecord>()
                .eq(CheckinRecord::getUserId, id)));
        java.time.LocalDate today = java.time.LocalDate.now();
        CheckinRecord y = checkinRecordMapper.selectOne(new LambdaQueryWrapper<CheckinRecord>()
                .eq(CheckinRecord::getUserId, id).eq(CheckinRecord::getCheckinDate, today.minusDays(1)));
        CheckinRecord t = checkinRecordMapper.selectOne(new LambdaQueryWrapper<CheckinRecord>()
                .eq(CheckinRecord::getUserId, id).eq(CheckinRecord::getCheckinDate, today));
        Integer cont = t != null ? t.getContinuousDays() : (y == null ? 0 : y.getContinuousDays());
        vo.setCheckinContinuous(cont == null ? 0 : cont);
        Integer aiRemain = aiCreditBalanceMapper.selectRemaining(id);
        vo.setAiCreditRemain(aiRemain == null ? 0 : aiRemain);
        vo.setBadgeCount(userBadgeMapper.selectCount(new LambdaQueryWrapper<com.ojtime.web.badge.entity.UserBadge>()
                .eq(com.ojtime.web.badge.entity.UserBadge::getUserId, id)));
        // 其他
        vo.setSignature(u.getSignature());
        vo.setRenameCount(u.getRenameCount());
        return vo;
    }

}
