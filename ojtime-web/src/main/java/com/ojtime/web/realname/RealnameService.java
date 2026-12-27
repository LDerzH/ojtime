package com.ojtime.web.realname;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.moderation.AccountReviewHistory;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.UnauthorizedException;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.realname.dto.RealnameMeVO;
import com.ojtime.web.realname.dto.RealnamePendingItemVO;
import com.ojtime.web.realname.dto.RealnamePendingPageVO;
import com.ojtime.web.realname.dto.RealnameReviewRequest;
import com.ojtime.web.realname.dto.RealnameSettingsVO;
import com.ojtime.web.realname.dto.RealnameSubmitRequest;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.role.entity.UserRole;
import com.ojtime.web.role.mapper.UserRoleMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 实名认证服务（阶段49）。
 *
 * <p><b>三态由角色驱动</b>：提交 / 通过 / 拒绝时，自动把用户从「旧状态角色」摘除并挂上新状态角色
 * （三个角色 id 存系统设置，见 {@link RealnameSettings}；站长可随时改绑，代码不写死）。</p>
 *
 * <p><b>门禁（鉴权层）</b>：</p>
 * <ul>
 *   <li>「访问什么功能」由其<b>角色权限点</b>决定：未实名 / 待审用户只挂「未实名组 / 待审组」
 *       角色（默认空权限），因此发帖/私信/AI/管理接口等一律因缺权限点被拒；做题（提交判题、
 *       看自己记录）为「登录即可」，不受影响。</li>
 *   <li><b>硬规则一</b>：{@code /api/admin/**} 已有 URL 闸门（需任意管理类权限点），
 *       未实名者无此类权限点 → 403。</li>
 *   <li><b>硬规则二</b>：实名审核接口（待审列表 / 通过 / 拒绝）需权限点
 *       {@link PermKeys#REALNAME_REVIEW}，未实名者不具备 → 403。</li>
 *   <li><b>豁免</b>：站点所有者（{@code is_owner}，权限恒为全量，含 user.manage）
 *       及拥有 {@link PermKeys#USER_MANAGE} / {@link PermKeys#REALNAME_REVIEW} 的用户不受门禁限制。</li>
 * </ul>
 */
@Service
public class RealnameService {

    private static final int MAX_REALNAME_LEN = 64;
    private static final int MAX_REASON_LEN = 255;
    private static final int MAX_PAGE_SIZE = 100;

    /** 内置「学生」角色名（未配置「未实名组」时的兜底默认角色）。 */
    private static final String BUILTIN_STUDENT_ROLE = "学生";

    private final UserMapper userMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final UserRoleMapper userRoleMapper;
    private final UserRoleService userRoleService;
    private final RoleService roleService;
    private final RealnameSettings realnameSettings;
    private final GradeService gradeService;
    private final AccountReviewHistory reviewHistory;
    private final com.ojtime.web.clazz.CampusScope campusScope;
    private final com.ojtime.web.clazz.TeachingScope teachingScope;
    private final com.ojtime.web.forcenotice.ForceNoticeService forceNotices;

    public RealnameService(UserMapper userMapper,
                           ClazzMapper clazzMapper,
                           ClazzMemberMapper clazzMemberMapper,
                           UserRoleMapper userRoleMapper,
                           UserRoleService userRoleService,
                           RoleService roleService,
                           RealnameSettings realnameSettings,
                           GradeService gradeService,
                           AccountReviewHistory reviewHistory,
                           com.ojtime.web.clazz.CampusScope campusScope,
                           com.ojtime.web.clazz.TeachingScope teachingScope,
                           com.ojtime.web.forcenotice.ForceNoticeService forceNotices) {
        this.userMapper = userMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.userRoleMapper = userRoleMapper;
        this.userRoleService = userRoleService;
        this.roleService = roleService;
        this.realnameSettings = realnameSettings;
        this.gradeService = gradeService;
        this.reviewHistory = reviewHistory;
        this.campusScope = campusScope;
        this.teachingScope = teachingScope;
        this.forceNotices = forceNotices;
    }

    // ==================================================================
    // 个人（我的实名）
    // ==================================================================

    /** 我的实名状态。 */
    public RealnameMeVO me() {
        CurrentUser cu = AuthUtils.requireUser();
        User u = userMapper.selectById(cu.id());
        if (u == null) {
            throw new UnauthorizedException("用户不存在");
        }
        return toMeVO(u, cu);
    }

    // ==================================================================
    // 提交
    // ==================================================================

    /**
     * 提交实名认证（realname + gradeId + clazzId?），状态 → 待审核，换挂「待审组」角色。
     *
     * <p>允许在「未提交 / 已拒绝」状态下提交；「待审核 / 已通过」拒绝（400）。</p>
     */
    @Audit(action = "realname.submit", targetType = "user")
    @Transactional
    public RealnameMeVO submit(RealnameSubmitRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        AuditContext.targetId(cu.id());
        AuditContext.targetName(cu.username());
        User u = userMapper.selectById(cu.id());
        if (u == null) {
            throw new UnauthorizedException("用户不存在");
        }
        int st = nz(u.getRealnameStatus());
        if (st == RealnameStatus.PENDING) {
            throw new IllegalArgumentException("已提交实名认证，请等待审核");
        }
        if (st == RealnameStatus.APPROVED) {
            throw new IllegalArgumentException("实名认证已通过；如需修改请联系管理员");
        }
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String realname = normalizeRealname(req.getRealname(), true);
        Long gradeId = gradeService.requireEnabledId(req.getGradeId());
        if (gradeId == null) {
            throw new IllegalArgumentException("请选择年级");
        }
        Long clazzId = validateClazz(req.getClazzId());

        // 校区（多校区改造 P2）：所填班级必须与本人校区一致；本人还没校区时按所填班级的校区落库
        Long clazzCampusId = null;
        if (clazzId != null) {
            Clazz cc = clazzMapper.selectById(clazzId);
            clazzCampusId = cc == null ? null : cc.getCampusId();
        }
        if (u.getCampusId() != null && clazzCampusId != null && !u.getCampusId().equals(clazzCampusId)) {
            throw new IllegalArgumentException("所选班级不属于你所在的校区");
        }
        // 多校区改造 R5：表单自选校区（无班级时也能定位归属）
        Long reqCampusId = req.getCampusId();
        if (reqCampusId != null) {
            if (u.getCampusId() != null && !u.getCampusId().equals(reqCampusId)) {
                throw new IllegalArgumentException("所选校区与你所在校区不一致");
            }
            if (clazzCampusId != null && !clazzCampusId.equals(reqCampusId)) {
                throw new IllegalArgumentException("所选班级不属于该校区");
            }
        }
        Long gradeCampusId = gradeService.campusIdOf(gradeId);
        Long effectiveCampus = reqCampusId != null ? reqCampusId
                : u.getCampusId() != null ? u.getCampusId()
                : clazzCampusId != null ? clazzCampusId : gradeCampusId;
        if (effectiveCampus != null && gradeCampusId != null && !gradeCampusId.equals(effectiveCampus)) {
            throw new IllegalArgumentException("所选年级不属于该校区");
        }
        validatePlacement(effectiveCampus, gradeId, clazzId);
        Long userCampusId = effectiveCampus;

        OffsetDateTime now = OffsetDateTime.now();
        LambdaUpdateWrapper<User> submitUw = new LambdaUpdateWrapper<User>()
                .eq(User::getId, u.getId())
                .set(User::getRealname, realname)
                .set(User::getGradeId, gradeId)
                .set(User::getRealnameStatus, RealnameStatus.PENDING)
                .set(User::getRealnameSubmitAt, now)
                .set(User::getRealnameReviewBy, null)
                .set(User::getRealnameReviewAt, null)
                .set(User::getRealnameRejectReason, null);
        if (req.getCultureClass() != null) {
            submitUw.set(User::getCultureClass, normalizeCultureClass(req.getCultureClass()));
        }
        if (u.getCampusId() == null && userCampusId != null) {
            submitUw.set(User::getCampusId, userCampusId);
        }
        userMapper.update(null, submitUw);

        if (clazzId != null) {
            addMembershipQuietly(clazzId, u.getId());
            notifyClazzTeacher(clazzId, realname, u.getUsername());
        }
        applyStatusRole(u.getId(), RealnameStatus.PENDING);
        return meOf(u.getId(), cu);
    }

    // ==================================================================
    // 审核
    // ==================================================================

    /** 待审实名分页列表（需 realname.review）。 */
    public RealnamePendingPageVO pending(long page, long size, String keyword) {
        CurrentUser cu = requireReview();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<>();
        qw.eq(User::getRealnameStatus, RealnameStatus.PENDING);
        // 校区（多校区改造 P2）：校区级审核人只看本校区；校级（realname.review.school）看全部
        Long scope = campusScope.resolve(cu, null, PermKeys.REALNAME_REVIEW_SCHOOL);
        if (scope != null) {
            qw.eq(User::getCampusId, scope);
        }
        // 普通教师再按「本人所带班级」收窄（多校区改造 R3，站长口径：只推到所填班级的教师那里）
        if (classScopedOnly(cu)) {
            java.util.Set<Long> classes = teachingScope.classes(cu);
            if (classes.isEmpty()) {
                RealnamePendingPageVO empty = new RealnamePendingPageVO();
                empty.setTotal(0);
                empty.setPage(p);
                empty.setSize(s);
                empty.setItems(new java.util.ArrayList<>());
                return empty;
            }
            String in = classes.stream().map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(","));
            qw.apply("id IN (SELECT user_id FROM clazz_member WHERE clazz_id IN (" + in + "))");
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> w.apply("lower(username) LIKE lower({0})", "%" + kw + "%")
                    .or().apply("lower(realname) LIKE lower({0})", "%" + kw + "%"));
        }
        qw.orderByAsc(User::getRealnameSubmitAt).orderByAsc(User::getId);

        Page<User> result = userMapper.selectPage(new Page<>(p, s), qw);
        RealnamePendingPageVO vo = new RealnamePendingPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (User u : result.getRecords()) {
            RealnamePendingItemVO item = new RealnamePendingItemVO();
            item.setUserId(u.getId());
            item.setUsername(u.getUsername());
            item.setRealname(u.getRealname());
            item.setGradeId(u.getGradeId());
            item.setCultureClass(u.getCultureClass());
            item.setGradeName(gradeService.nameOf(u.getGradeId()));
            Clazz c = firstClazzOf(u.getId());
            if (c != null) {
                item.setClazzId(c.getId());
                item.setClazzName(c.getName());
            }
            item.setSubmitAt(u.getRealnameSubmitAt());
            vo.getItems().add(item);
        }
        return vo;
    }

    /**
     * 审核通过（需 realname.review）。可携带纠正后的 realname / gradeId / clazzId（改派后再通过）。
     */
    @Audit(action = "realname.approve", targetType = "user", idArg = 0)
    @Transactional
    public RealnameMeVO approve(Long userId, RealnameReviewRequest req) {
        CurrentUser cu = requireReview();
        User u = requireUserForReview(userId);
        assertReviewScope(cu, u);
        AuditContext.before(u);
        AuditContext.targetName(u.getUsername());
        if (nz(u.getRealnameStatus()) != RealnameStatus.PENDING) {
            throw new IllegalArgumentException("该用户当前不在待审核状态");
        }
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        LambdaUpdateWrapper<User> uw = new LambdaUpdateWrapper<User>().eq(User::getId, userId);
        if (req != null && req.getRealname() != null) {
            uw.set(User::getRealname, normalizeRealname(req.getRealname(), true));
        }
        Long gradeId = u.getGradeId();
        if (req != null && req.getGradeId() != null) {
            gradeId = gradeService.requireEnabledId(req.getGradeId());
            if (gradeId == null) {
                throw new IllegalArgumentException("年级无效");
            }
            uw.set(User::getGradeId, gradeId);
        }
        Long clazzId = reviewClass(cu, req == null ? null : req.getClazzId());
        Long campusId = validatePlacement(u.getCampusId(), gradeId, clazzId);
        if (u.getCampusId() == null && campusId != null) {
            uw.set(User::getCampusId, campusId);
        }
        uw.set(User::getRealnameStatus, RealnameStatus.APPROVED)
                .set(User::getRealnameReviewBy, cu.id())
                .set(User::getRealnameReviewAt, reviewedAt)
                .set(User::getRealnameRejectReason, null);
        userMapper.update(null, uw);

        if (clazzId != null) {
            addMembershipQuietly(clazzId, userId);
        }
        applyStatusRole(userId, RealnameStatus.APPROVED);
        reviewHistory.record(userId, "realname", "approve", null, reviewedAt);
        return meOf(userId, cu);
    }

    /** 审核拒绝（需 realname.review），状态 → 已拒绝，换挂「未实名组」角色（可重新提交）。 */
    @Audit(action = "realname.reject", targetType = "user", idArg = 0)
    @Transactional
    public RealnameMeVO reject(Long userId, RealnameReviewRequest req) {
        CurrentUser cu = requireReview();
        User u = requireUserForReview(userId);
        assertReviewScope(cu, u);
        AuditContext.before(u);
        AuditContext.targetName(u.getUsername());
        if (nz(u.getRealnameStatus()) != RealnameStatus.PENDING) {
            throw new IllegalArgumentException("该用户当前不在待审核状态");
        }
        String reason = normalizeReason(req == null ? null : req.getReason());
        if (reason == null) {
            throw new IllegalArgumentException("请填写实名审核拒绝原因");
        }
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getRealnameStatus, RealnameStatus.REJECTED)
                .set(User::getRealnameReviewBy, cu.id())
                .set(User::getRealnameReviewAt, reviewedAt)
                .set(User::getRealnameRejectReason, reason));
        applyStatusRole(userId, RealnameStatus.REJECTED);
        reviewHistory.record(userId, "realname", "reject", reason, reviewedAt);
        return meOf(userId, cu);
    }

    // ==================================================================
    // 设置（三态角色绑定）
    // ==================================================================

    public RealnameSettingsVO settings() {
        return realnameSettings.snapshot();
    }

    @Audit(action = "realname.settings.update", targetType = "realname_settings")
    @Transactional
    public RealnameSettingsVO updateSettings(Long unverifiedRoleId, Long pendingRoleId, Long approvedRoleId) {
        return realnameSettings.update(unverifiedRoleId, pendingRoleId, approvedRoleId);
    }

    // ==================================================================
    // 供注册 / 新增用户复用
    // ==================================================================

    /**
     * 新建用户（注册 / 管理员添加）时的默认角色 id：优先「未实名组」（未配置则回退内置「学生」）。
     *
     * <p>若「未实名组」已配置，则新用户只挂该角色（默认空权限），达到「未实名者不能使用
     * 发帖/私信/AI 等非做题功能」的效果；审核通过后再换挂「已通过角色」（默认学生）。</p>
     *
     * @return 角色 id（都找不到时返回 null —— 新用户将无任何权限，属安全收敛）
     */
    public Long defaultRoleIdForNewUser() {
        Long unverified = realnameSettings.roleIdForStatus(RealnameStatus.UNSUBMITTED);
        if (unverified != null) {
            return unverified;
        }
        return roleService.findRoleIdByName(BUILTIN_STUDENT_ROLE);
    }

    // ==================================================================
    // 门禁辅助
    // ==================================================================

    /** 是否豁免实名门禁：站点所有者 / 拥有 user.manage / realname.review 权限点。 */
    public boolean isExempt(CurrentUser cu) {
        if (cu == null) {
            return false;
        }
        if (roleService.isProtected(cu.id())) {
            return true;
        }
        return PermissionService.has(cu, PermKeys.USER_MANAGE)
                || PermissionService.has(cu, PermKeys.REALNAME_REVIEW);
    }

    /** 用户是否已通过实名。 */
    public boolean hasPassed(Long userId) {
        if (userId == null) {
            return false;
        }
        User u = userMapper.selectById(userId);
        return u != null && nz(u.getRealnameStatus()) == RealnameStatus.APPROVED;
    }

    /**
     * 用户的实名状态（0/1/2/3）；用户不存在 → 视为未提交(0)。
     *
     * <p>供实名硬闸门（{@link com.ojtime.web.auth.RealnameGateFilter}）逐请求判定使用。</p>
     */
    public int realnameStatusOf(Long userId) {
        if (userId == null) {
            return RealnameStatus.UNSUBMITTED;
        }
        User u = userMapper.selectById(userId);
        return u == null ? RealnameStatus.UNSUBMITTED : nz(u.getRealnameStatus());
    }

    // ==================================================================
    // 新建用户（批量导入 / 管理员添加）的实名与初始角色
    // ==================================================================

    /**
     * 为「新建用户」按其实名信息设置初始状态与角色（统一入口，杜绝各处在直接硬编码挂内置「学生」角色）。
     *
     * <p><b>规则</b>：</p>
     * <ul>
     *   <li>{@code realname} 非空 <b>且</b> {@code gradeId != null}（年级已匹配到年级字典）
     *       → 视为<b>已实名</b>：{@code realname_status=2}，写入 {@code grade_id}（及班级成员关系），
     *       并挂「通过」角色（{@link RealnameSettings#KEY_APPROVED}，未配置时回退内置「学生」）。</li>
     *   <li>否则 → {@code realname_status=0}，挂「未实名组」角色（{@link #defaultRoleIdForNewUser()}）。</li>
     * </ul>
     *
     * <p>调用方需已把 {@code realname}（文本）落库；本方法负责状态 / {@code grade_id} / 班级成员 / 角色。</p>
     *
     * @param userId   新建用户 id
     * @param realname 真实姓名（可空）
     * @param gradeId  已匹配到的年级 id（匹配不上请传 null；本方法不再做匹配）
     * @param clazzId  已匹配到的班级 id（可空；非空且已实名时写入班级成员关系）
     * @return 是否被判定为「已实名」
     */
    @Transactional
    public boolean assignInitialRealname(Long userId, String realname, Long gradeId, Long clazzId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        String name = normalizeRealname(realname, false);
        boolean approved = name != null && gradeId != null;
        int status = approved ? RealnameStatus.APPROVED : RealnameStatus.UNSUBMITTED;

        LambdaUpdateWrapper<User> uw = new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getRealnameStatus, status)
                .set(User::getGradeId, approved ? gradeId : null);
        if (approved) {
            uw.set(User::getRealname, name)
                    .set(User::getRealnameSubmitAt, OffsetDateTime.now())
                    .set(User::getRealnameReviewAt, OffsetDateTime.now());
        }
        userMapper.update(null, uw);

        if (approved && clazzId != null) {
            addMembershipQuietly(clazzId, userId);
        }
        Long roleId = approved ? approvedRoleId() : defaultRoleIdForNewUser();
        if (roleId != null) {
            userRoleService.assignRole(userId, roleId);
        }
        return approved;
    }

    /** 「通过」角色 id：优先 {@code realname.role.approved}，未配置时回退内置「学生」（找不到返回 null）。 */
    private Long approvedRoleId() {
        Long id = realnameSettings.roleIdForStatus(RealnameStatus.APPROVED);
        if (id != null) {
            return id;
        }
        return roleService.findRoleIdByName(BUILTIN_STUDENT_ROLE);
    }

    /**
     * 管理员代实名：替指定用户填写实名信息并<b>直接通过</b>（无需对方操作、免提交/审核流程）。
     *
     * <p>需权限点 {@code realname.review}。姓名与年级必填；班级可选（填写则加入该教学班）。
     * 状态直接置为「已通过」并换挂「通过」角色。</p>
     *
     * @param userId 目标用户
     * @param req    姓名 / 年级 / 班级
     */
    @Audit(action = "realname.fill", targetType = "user", idArg = 0)
    @Transactional
    public RealnameMeVO fill(Long userId, RealnameReviewRequest req) {
        CurrentUser cu = requireReview();
        User u = requireUserForReview(userId);
        assertReviewScope(cu, u);
        AuditContext.before(u);
        AuditContext.targetName(u.getUsername());
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String realname = normalizeRealname(req.getRealname(), true);
        // 教师 / 管理员无年级属性：年级可空（且不写入年级、不加班级）；学生必须选年级。
        // 身份口径（站长 2026-10-06）：教师/管理员 = 持有 identity.teacher / identity.admin 标志点；
        // 仅持其它教师级权限点不算。此类身份「无年级」。
        boolean targetStaff = roleService.isTeacherIdentity(userId);
        Long gradeId = null;
        Long clazzId = null;
        if (!targetStaff) {
            gradeId = gradeService.requireEnabledId(req.getGradeId());
            if (gradeId == null) {
                throw new IllegalArgumentException("请选择年级");
            }
            clazzId = reviewClass(cu, req.getClazzId());
        }

        Long campusId = validatePlacement(u.getCampusId(), gradeId, clazzId);
        OffsetDateTime reviewedAt = OffsetDateTime.now();
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(u.getCampusId() == null && campusId != null, User::getCampusId, campusId)
                .set(User::getRealname, realname)
                .set(req.getCultureClass() != null, User::getCultureClass, normalizeCultureClass(req.getCultureClass()))
                .set(User::getGradeId, gradeId)
                .set(User::getRealnameStatus, RealnameStatus.APPROVED)
                .set(User::getRealnameSubmitAt, OffsetDateTime.now())
                .set(User::getRealnameReviewBy, cu.id())
                .set(User::getRealnameReviewAt, reviewedAt)
                .set(User::getRealnameRejectReason, null));

        if (clazzId != null) {
            addMembershipQuietly(clazzId, userId);
        }
        applyStatusRole(userId, RealnameStatus.APPROVED);
        reviewHistory.record(userId, "realname", "fill", null, reviewedAt);
        return meOf(userId, cu);
    }

    /**
     * 审核范围（多校区改造 P2）：校级（realname.review.school）= 全部校区；
     * 校区级 = 本校区。未设置校区的申请由校级审核。
     */
    private void assertReviewScope(CurrentUser cu, User target) {
        if (campusScope.canCross(cu, PermKeys.REALNAME_REVIEW_SCHOOL)) {
            return;
        }
        Long own = campusScope.campusIdOf(cu);
        Long tgt = target.getCampusId();
        if (own == null || !own.equals(tgt)) {
            throw new AccessDeniedException("无权审核其他校区的实名申请");
        }
        if (classScopedOnly(cu) && !teachingScope.managesStudent(cu, target.getId())) {
            throw new AccessDeniedException("只能审核本人所带班级的学生");
        }
    }

    /** 普通教师（无校级、也非校区级管理者）：实名审核范围收窄到本人所带班级。 */
    private boolean classScopedOnly(CurrentUser cu) {
        if (campusScope.canCross(cu, PermKeys.REALNAME_REVIEW_SCHOOL)) {
            return false;
        }
        return !PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY)
                && !PermissionService.has(cu, PermKeys.CLAZZ_EDIT_SCHOOL);
    }

    private Long reviewClass(CurrentUser reviewer, Long clazzId) {
        Long validatedId = validateClazz(clazzId);
        if (validatedId != null && classScopedOnly(reviewer)
                && !teachingScope.classes(reviewer).contains(validatedId)) {
            throw new AccessDeniedException("只能改派到本人所带班级");
        }
        return validatedId;
    }

    private Long validatePlacement(Long userCampus, Long gradeId, Long clazzId) {
        Long gradeCampus = gradeId == null ? null : gradeService.campusIdOf(gradeId);
        Long campus = userCampus == null ? gradeCampus : userCampus;
        if (gradeCampus != null && !gradeCampus.equals(campus)) {
            throw new IllegalArgumentException("所选年级不属于用户校区");
        }
        if (clazzId != null) {
            Clazz clazz = clazzMapper.selectById(clazzId);
            if (clazz == null || !java.util.Objects.equals(gradeId, clazz.getGradeId())
                    || !java.util.Objects.equals(campus, clazz.getCampusId())) {
                throw new IllegalArgumentException("所选班级与校区或年级不一致");
            }
        }
        return campus;
    }

    /** 校验实名审核权限点（未实名者不具备 → 403）。返回当前审核人。 */
    public CurrentUser requireReview() {
        return PermissionService.require(PermKeys.REALNAME_REVIEW, "无权限审核实名认证");
    }

    // ==================================================================
    // 内部
    // ==================================================================

    /**
     * 实名提交后通知所填班级的班主任（多校区改造 R3）。
     * 只发给该班 owner（clazz.owner_id），不群发、不跨班；通知失败不影响提交。
     */
    private void notifyClazzTeacher(Long clazzId, String realname, String username) {
        try {
            Clazz c = clazzMapper.selectById(clazzId);
            if (c == null || c.getOwnerId() == null) {
                return;
            }
            com.ojtime.web.forcenotice.dto.ForceNoticeCreateRequest req =
                    new com.ojtime.web.forcenotice.dto.ForceNoticeCreateRequest();
            req.setTitle("实名认证待审核");
            req.setContent("学生 " + (realname == null || realname.isBlank() ? username : realname)
                    + "（" + username + "）提交了实名认证，所填班级：" + c.getName()
                    + "。请到后台「实名审核」处理。");
            req.setTargetType("user");
            req.setTargetIds(java.util.List.of(c.getOwnerId()));
            req.setLevel("normal");
            forceNotices.createAsSystem(req, null);
        } catch (Exception e) {
            // 通知失败不回滚提交
        }
    }

    /** 换状态角色：先摘除三个已配置的状态角色，再挂上目标状态角色。 */
    private void applyStatusRole(Long userId, int status) {
        for (Long rid : realnameSettings.statusRoleIds()) {
            userRoleMapper.delete(new LambdaQueryWrapper<UserRole>()
                    .eq(UserRole::getUserId, userId)
                    .eq(UserRole::getRoleId, rid));
        }
        Long target = realnameSettings.roleIdForStatus(status);
        if (target != null) {
            userRoleService.assignRole(userId, target);
        }
    }

    private User requireUserForReview(Long userId) {
        User u = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getId, userId).last("FOR UPDATE"));
        if (u == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
        return u;
    }

    private RealnameMeVO meOf(Long userId, CurrentUser cu) {
        User u = userMapper.selectById(userId);
        if (u == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
        return toMeVO(u, cu);
    }

    private RealnameMeVO toMeVO(User u, CurrentUser cu) {
        RealnameMeVO vo = new RealnameMeVO();
        vo.setUserId(u.getId());
        vo.setUsername(u.getUsername());
        vo.setRealname(u.getRealname());
        int st = nz(u.getRealnameStatus());
        vo.setStatus(st);
        vo.setStatusLabel(RealnameStatus.labelOf(st));
        vo.setGradeId(u.getGradeId());
        vo.setGradeName(gradeService.nameOf(u.getGradeId()));
        vo.setCultureClass(u.getCultureClass());
        Clazz c = firstClazzOf(u.getId());
        if (c != null) {
            vo.setClazzId(c.getId());
            vo.setClazzName(c.getName());
        }
        vo.setSubmitAt(u.getRealnameSubmitAt());
        vo.setReviewAt(u.getRealnameReviewAt());
        vo.setReviewBy(u.getRealnameReviewBy());
        if (u.getRealnameReviewBy() != null) {
            User reviewer = userMapper.selectById(u.getRealnameReviewBy());
            vo.setReviewerName(reviewer == null ? null : reviewer.getUsername());
        }
        vo.setRejectReason(u.getRealnameRejectReason());
        vo.setPassed(st == RealnameStatus.APPROVED);
        // exempt 针对「当前登录者」；审核人视角自身豁免，学生视角忽略
        vo.setExempt(cu != null && u.getId().equals(cu.id()) ? isExempt(cu) : false);
        return vo;
    }

    /** 用户最近加入的一个教学班（未删除）；无则 null。 */
    private Clazz firstClazzOf(Long userId) {
        List<ClazzMember> ms = clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getUserId, userId)
                .orderByAsc(ClazzMember::getJoinedAt));
        for (ClazzMember m : ms) {
            Clazz c = clazzMapper.selectById(m.getClazzId());
            if (c != null && !Boolean.TRUE.equals(c.getDeleted())) {
                return c;
            }
        }
        return null;
    }

    private static String normalizeCultureClass(String value) {
        if (value == null) return null;
        String trimmed = value.strip();
        if (trimmed.length() > 32 || trimmed.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("文化课班级最多 32 字，且不能包含控制字符");
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private Long validateClazz(Long clazzId) {
        if (clazzId == null) {
            return null;
        }
        Clazz c = clazzMapper.selectById(clazzId);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            throw new IllegalArgumentException("班级不存在: id=" + clazzId);
        }
        return c.getId();
    }

    private void addMembershipQuietly(Long clazzId, Long userId) {
        Long c = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId)
                .eq(ClazzMember::getUserId, userId));
        if (c != null && c > 0) {
            return;
        }
        ClazzMember m = new ClazzMember();
        m.setClazzId(clazzId);
        m.setUserId(userId);
        m.setRole(0);
        m.setJoinedAt(OffsetDateTime.now());
        clazzMemberMapper.insert(m);
    }

    private String normalizeRealname(String value, boolean required) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("真实姓名不能为空");
            }
            return null;
        }
        ContentLimitService.check(LimitSettings.REALNAME_NAME, v);
        if (v.length() > MAX_REALNAME_LEN) {
            throw new IllegalArgumentException("真实姓名不能超过 " + MAX_REALNAME_LEN + " 个字符");
        }
        return v;
    }

    private String normalizeReason(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.isEmpty()) {
            return null;
        }
        if (v.length() > MAX_REASON_LEN) {
            throw new IllegalArgumentException("拒绝理由不能超过 " + MAX_REASON_LEN + " 个字符");
        }
        return v;
    }

    private static int nz(Integer v) {
        return v == null ? RealnameStatus.UNSUBMITTED : v;
    }
}
