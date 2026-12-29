package com.ojtime.web.clazz;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AccountValidator;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.clazz.dto.ClazzCreateRequest;
import com.ojtime.web.clazz.dto.ClazzDetailVO;
import com.ojtime.web.clazz.dto.ClazzListItemVO;
import com.ojtime.web.clazz.dto.ClazzMemberVO;
import com.ojtime.web.clazz.dto.ClazzPageVO;
import com.ojtime.web.clazz.dto.ClazzUpdateRequest;
import com.ojtime.web.clazz.dto.ClassScheduleSaveItem;
import com.ojtime.web.clazz.dto.ClassScheduleVO;
import com.ojtime.web.clazz.entity.ClassSchedule;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClassScheduleMapper;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.UserRoleService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 班级服务：建班、加入/退出、批量加人、成员查询。
 *
 * <p>权限规则（阶段 8）：</p>
 * <ul>
 *   <li>列表：管理员看全部；教师看自己创建的 + 自己加入的；学生只看自己加入的班。</li>
 *   <li>创建：教师/管理员。</li>
 *   <li>详情：创建者 / 管理员 / 班内成员可见，其余 404。</li>
 *   <li>更新/删除/加人/踢人：管理员任意；教师仅能操作自己创建的班（owner 规则）。</li>
 *   <li>加入：任意登录用户凭加入码加入（学生角色）；退出：成员本人。</li>
 * </ul>
 */
@Service
public class ClazzService {

    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final UserMapper userMapper;
    private final GradeService gradeService;
    private final UserRoleService userRoleService;
    private final ClazzFeatureService clazzFeatureService;
    private final ClassScheduleMapper classScheduleMapper;
    private final CampusScope campusScope;
    private final com.ojtime.web.campus.CampusService campusService;

    private final RealnameMasker realnameMasker;

    public ClazzService(
                      RealnameMasker realnameMasker,
                  ClazzMapper clazzMapper,
                        ClazzMemberMapper clazzMemberMapper,
                        UserMapper userMapper,
                        GradeService gradeService,
                        UserRoleService userRoleService,
                        ClazzFeatureService clazzFeatureService,
                        ClassScheduleMapper classScheduleMapper,
                        CampusScope campusScope,
                        com.ojtime.web.campus.CampusService campusService) {

        this.realnameMasker = realnameMasker;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.userMapper = userMapper;
        this.gradeService = gradeService;
        this.userRoleService = userRoleService;
        this.clazzFeatureService = clazzFeatureService;
        this.classScheduleMapper = classScheduleMapper;
        this.campusScope = campusScope;
        this.campusService = campusService;
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    /**
     * 按年级取「教学班」简要列表（阶段49）：供实名认证表单「选班级」下拉。
     *
     * <p>只返回 id / 名称 / 年级 id，不做权限限制（实名未通过的登录用户也能调用），
     * 但不泄露加入码、成员等敏感信息。gradeId 为空则返回全部未删除班级。</p>
     */
    public List<com.ojtime.web.clazz.dto.ClazzBriefVO> listBriefByGrade(Long gradeId) {
        LambdaQueryWrapper<Clazz> qw = new LambdaQueryWrapper<>();
        qw.eq(Clazz::getDeleted, false);
        if (gradeId != null) {
            qw.eq(Clazz::getGradeId, gradeId);
        } else {
            Long own = campusScope.campusIdOf(AuthUtils.currentUser());
            if (own != null) {
                qw.eq(Clazz::getCampusId, own);
            }
        }
        qw.last(ClazzMapper.DISPLAY_ORDER);
        List<com.ojtime.web.clazz.dto.ClazzBriefVO> out = new ArrayList<>();
        for (Clazz c : clazzMapper.selectList(qw)) {
            com.ojtime.web.clazz.dto.ClazzBriefVO v = new com.ojtime.web.clazz.dto.ClazzBriefVO();
            v.setId(c.getId());
            v.setName(c.getName());
            v.setGradeId(c.getGradeId());
            out.add(v);
        }
        return out;
    }

    public ClazzPageVO list(long page, long size, String keyword) {
        return list(page, size, keyword, null);
    }

    /** 列表（可按校区筛选；多校区改造 R5b）。 */
    public ClazzPageVO list(long page, long size, String keyword, Long campusId) {
        CurrentUser cu = AuthUtils.requireUser();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Clazz> qw = new LambdaQueryWrapper<>();
        qw.eq(Clazz::getDeleted, false);
        if (keyword != null && !keyword.isBlank()) {
            qw.apply("lower(name) LIKE lower({0})", "%" + keyword.trim() + "%");
        }
        if (campusId != null) {
            // 校区级用户只能筛自己校区（resolve 里做 403 判定）；校级可任意
            campusScope.resolve(cu, campusId, PermKeys.CLAZZ_EDIT_SCHOOL);
            qw.eq(Clazz::getCampusId, campusId);
        }

        if (PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY)
                && campusScope.canCross(cu, PermKeys.CLAZZ_EDIT_SCHOOL)) {
            // 校级管理员：全部校区
        } else if (PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY)) {
            // 校区级管理员：本校区全部
            qw.eq(Clazz::getCampusId, campusScope.requireOwnCampusId(cu));
        } else {
            List<Long> memberIds = memberClazzIds(cu.id());
            if (PermissionService.has(cu, PermKeys.CLAZZ_VIEW_STAFF)) {
                // 教师：自己创建的 + 自己加入的
                if (memberIds.isEmpty()) {
                    qw.eq(Clazz::getOwnerId, cu.id());
                } else {
                    qw.and(w -> w.eq(Clazz::getOwnerId, cu.id()).or().in(Clazz::getId, memberIds));
                }
            } else {
                // 学生：自己加入的
                if (memberIds.isEmpty()) {
                    return emptyPage(p, s);
                }
                qw.in(Clazz::getId, memberIds);
            }
        }

        qw.last(ClazzMapper.DISPLAY_ORDER);
        Page<Clazz> result = clazzMapper.selectPage(new Page<>(p, s), qw);

        ClazzPageVO vo = new ClazzPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        Set<Long> staffIds = userRoleService.staffUserIds();
        for (Clazz c : result.getRecords()) {
            ClazzListItemVO item = new ClazzListItemVO();
            item.setId(c.getId());
            item.setName(c.getName());
            item.setDescription(c.getDescription());
            item.setOwnerId(c.getOwnerId());
            User owner = c.getOwnerId() == null ? null : userMapper.selectById(c.getOwnerId());
            item.setOwnerUsername(owner == null ? null : owner.getUsername());
            item.setGradeId(c.getGradeId());
            item.setGradeName(gradeService.nameOf(c.getGradeId()));
            item.setCampusId(c.getCampusId());
            item.setCampusName(campusService.nameOf(c.getCampusId()));
            item.setMemberCount(countMembers(c.getId()));
            item.setStudentCount(studentUserIds(c.getId()).size());
            item.setMyRole(myRoleLabel(c, cu, staffIds));
            var teachers = teachersOf(c, staffIds);
            item.setTeachers(teachers);
            item.setTeacherUsernames(teachers.stream().map(ClazzListItemVO.Teacher::username).toList());
            item.setCreatedAt(c.getCreatedAt());
            vo.getItems().add(item);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 详情
    // ------------------------------------------------------------------

    public ClazzDetailVO getDetail(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Clazz clazz = requireVisible(id);
        boolean privileged = PermissionService.viewStaff(cu, PermKeys.CLAZZ_VIEW_STAFF);
        Set<Long> staffIds = userRoleService.staffUserIds();

        ClazzDetailVO vo = new ClazzDetailVO();
        vo.setId(clazz.getId());
        vo.setName(clazz.getName());
        vo.setDescription(clazz.getDescription());
        vo.setGradeId(clazz.getGradeId());
        vo.setGradeName(gradeService.nameOf(clazz.getGradeId()));
        vo.setOwnerId(clazz.getOwnerId());
        User owner = clazz.getOwnerId() == null ? null : userMapper.selectById(clazz.getOwnerId());
        vo.setOwnerUsername(owner == null ? null : owner.getUsername());
        vo.setIsOwner(clazz.getOwnerId() != null && clazz.getOwnerId().equals(cu.id()));
        vo.setMyRole(myRoleLabel(clazz, cu, staffIds));
        vo.setCreatedAt(clazz.getCreatedAt());
        // 班级功能开关（阶段68）——仅教师/管理员可见，学生成员不下发
        if (privileged) {
            vo.setFeatures(clazzFeatureService.clazzFeatures(id));
        }
        vo.setSchedules(listSchedules(id));

        List<ClazzMember> members = clazzMemberMapper.selectList(
                new LambdaQueryWrapper<ClazzMember>()
                        .eq(ClazzMember::getClazzId, id)
                        .orderByAsc(ClazzMember::getJoinedAt));
        vo.setMemberCount(members.size());
        for (ClazzMember m : members) {
            User u = userMapper.selectById(m.getUserId());
            if (u == null) {
                continue;
            }
            ClazzMemberVO mvo = new ClazzMemberVO();
            mvo.setUserId(u.getId());
            mvo.setUsername(u.getUsername());
            // 阶段55：非 staff 查看者看不到他人真名（本人恒可见）
            mvo.setRealname(realnameMasker.mask(u.getRealname(), u.getId(), cu));
            mvo.setCultureClass(privileged || u.getId().equals(cu.id()) ? u.getCultureClass() : null);
            // 阶段68：按身份权限点判定教师/助教，不再读 clazz_member.role
            mvo.setTeacher(staffIds.contains(u.getId()));
            mvo.setJoinedAt(m.getJoinedAt());
            vo.getMembers().add(mvo);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    @Audit(action = "clazz.create", targetType = "clazz")
    @Transactional
    public ClazzDetailVO create(ClazzCreateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_CREATE, "仅教师或管理员可执行该操作");
        String name = trim(req.getName());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("班级名称不能为空");
        }

        ContentLimitService.check(LimitSettings.CLAZZ_NAME, name);
        ContentLimitService.check(LimitSettings.CLAZZ_DESCRIPTION, req.getDescription());

        Long gradeId = gradeService.requireEnabledId(req.getGradeId());
        Long campusId = gradeId == null ? null : gradeService.campusIdOf(gradeId);
        if (campusId == null) {
            campusId = campusScope.requireOwnCampusId(cu);
        }
        // 校区级管理者只能在本人校区建班；跨校区建班需 clazz.edit.school
        campusScope.resolveForWrite(cu, campusId, PermKeys.CLAZZ_EDIT_SCHOOL);

        Clazz clazz = new Clazz();
        clazz.setName(name);
        clazz.setOwnerId(cu.id());
        clazz.setCampusId(campusId);
        clazz.setDescription(req.getDescription());
        clazz.setGradeId(gradeId);
        clazz.setDeleted(false);
        clazzMapper.insert(clazz);

        return getDetail(clazz.getId());
    }

    @Audit(action = "clazz.update", targetType = "clazz", idArg = 0)
    @Transactional
    public ClazzDetailVO update(Long id, ClazzUpdateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_EDIT_OWN, "仅教师或管理员可执行该操作");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);
        AuditContext.before(clazz);

        if (req.getName() != null && !req.getName().isBlank()) {
            clazz.setName(trim(req.getName()));
        }
        if (req.getDescription() != null) {
            clazz.setDescription(req.getDescription());
        }
        // 年级（阶段49）：null=不改；0=清空；>0=设为该年级（须为启用中的年级）
        boolean clearGrade = req.getGradeId() != null && req.getGradeId() == 0L;
        if (req.getGradeId() != null && !clearGrade) {
            Long gid = gradeService.requireEnabledId(req.getGradeId());
            Long gCampus = gid == null ? null : gradeService.campusIdOf(gid);
            if (gCampus != null) {
                campusScope.resolveForWrite(cu, gCampus, PermKeys.CLAZZ_EDIT_SCHOOL);
                clazz.setCampusId(gCampus);
            }
            clazz.setGradeId(gid);
        }
        ContentLimitService.check(LimitSettings.CLAZZ_NAME, clazz.getName());
        ContentLimitService.check(LimitSettings.CLAZZ_DESCRIPTION, clazz.getDescription());
        clazz.setUpdatedAt(OffsetDateTime.now());
        clazzMapper.updateById(clazz);
        if (clearGrade) {
            // updateById 默认跳过 null 字段，清空须用显式 UPDATE
            clazzMapper.update(null, new LambdaUpdateWrapper<Clazz>()
                    .eq(Clazz::getId, id)
                    .set(Clazz::getGradeId, null));
        }
        return getDetail(clazz.getId());
    }

    /** 软删除班级。 */
    @Audit(action = "clazz.delete", targetType = "clazz", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_DELETE, "仅教师或管理员可执行该操作");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);
        AuditContext.before(clazz);
        clazz.setDeleted(true);
        clazz.setUpdatedAt(OffsetDateTime.now());
        clazzMapper.updateById(clazz);
    }

        /**
     * 批量添加成员（教师/管理员）。
     *
     * <p>阶段68：按目标用户的「身份权限点」自动归类——教师/管理员入班不受「唯一班」限制；
     * 学生仅能在一个班（已在其他班 → 报错并提示班名）。不再写入 {@code clazz_member.role}。</p>
     */
    @Audit(action = "clazz.member.add", targetType = "clazz", idArg = 0)
    @Transactional
    public ClazzDetailVO addMembers(Long id, List<Long> userIds) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_MEMBER, "仅教师或管理员可执行该操作");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);

        List<Long> ids = userIds == null ? List.of() : userIds.stream().distinct().toList();
        Set<Long> staffIds = userRoleService.staffUserIds();
        for (Long uid : ids) {
            if (uid == null) {
                throw new IllegalArgumentException("用户 id 不能为空");
            }
            User target = userMapper.selectById(uid);
            if (target == null) {
                throw new IllegalArgumentException("用户不存在: id=" + uid);
            }
            if (!clazz.getCampusId().equals(target.getCampusId())) {
                throw new IllegalArgumentException("用户与教学班必须属于同一校区");
            }
            if (isMember(clazz.getId(), uid)) {
                throw new IllegalArgumentException("用户「" + target.getUsername() + "」已在本班");
            }
            if (!staffIds.contains(uid)) {
                assertStudentSingleClass(uid, clazz.getId());
            }
            addMemberQuietly(clazz.getId(), uid);
        }
        return getDetail(clazz.getId());
    }

    /**
     * 把「教师/管理员」身份的用户绑进班级（阶段68）。
     *
     * <p>校验每个目标用户必须持身份权限点（{@code identity.teacher}/{@code identity.admin}），
     * 否则 400。教师/管理员可同时在多个班，无「唯一班」限制。</p>
     */
    @Audit(action = "clazz.teacher.add", targetType = "clazz", idArg = 0)
    @Transactional
    public ClazzDetailVO addTeachers(Long id, List<Long> userIds) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_MEMBER, "仅教师或管理员可执行此操作");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);

        List<Long> ids = userIds == null ? List.of() : userIds.stream().distinct().toList();
        Set<Long> staffIds = userRoleService.staffUserIds();
        for (Long uid : ids) {
            if (uid == null) {
                throw new IllegalArgumentException("用户 id 不能为空");
            }
            User target = userMapper.selectById(uid);
            if (target == null) {
                throw new IllegalArgumentException("用户不存在: id=" + uid);
            }
            if (!staffIds.contains(uid)) {
                throw new IllegalArgumentException(
                        "用户「" + target.getUsername() + "」不是教师/管理员（未持教师身份），不能设为任课教师");
            }
            if (!clazz.getCampusId().equals(target.getCampusId())) {
                throw new IllegalArgumentException("用户与教学班必须属于同一校区");
            }
            if (isMember(clazz.getId(), uid)) {
                throw new IllegalArgumentException("用户「" + target.getUsername() + "」已在本班");
            }
            addMemberQuietly(clazz.getId(), uid);
        }
        return getDetail(clazz.getId());
    }

    public record CultureClassVO(String cultureClass) {}
    public record BatchCultureClassItem(Long userId, String key, String cultureClass) {}
    public record BatchCultureClassResultVO(int updated, List<String> skipped) {}

    /** 更新本班成员的文化课班级（教师/管理员可编辑自己班或本校区/全校）。 */
    @Audit(action = "clazz.member.culture_class", targetType = "clazz", idArg = 0)
    @Transactional
    public CultureClassVO updateMemberCultureClass(Long id, Long userId, String rawCultureClass) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_MEMBER, "无权限管理班级成员");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);
        Long cnt = clazzMemberMapper.selectCount(
                new LambdaQueryWrapper<ClazzMember>()
                        .eq(ClazzMember::getClazzId, id)
                        .eq(ClazzMember::getUserId, userId));
        if (cnt == null || cnt == 0) {
            throw new ResourceNotFoundException("该用户不是本班成员");
        }
        if (userRoleService.staffUserIds().contains(userId)) {
            throw new IllegalArgumentException("教师/管理员无需设置文化课班级");
        }
        String value = AccountValidator.normalizeCultureClass(rawCultureClass);
        User target = userMapper.selectById(userId);
        AuditContext.put("targetUserId", userId);
        AuditContext.put("beforeCultureClass", target == null ? null : target.getCultureClass());
        AuditContext.put("afterCultureClass", value);
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getCultureClass, value));
        return new CultureClassVO(value);
    }

    /** 批量更新本班学生的文化课班级（支持按用户 ID、用户名或唯一真实姓名匹配）。 */
    @Audit(action = "clazz.member.culture_class.batch", targetType = "clazz", idArg = 0)
    @Transactional
    public BatchCultureClassResultVO batchUpdateMemberCultureClasses(Long id, List<BatchCultureClassItem> items) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_MEMBER, "无权限管理班级成员");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);
        if (items == null || items.isEmpty()) {
            return new BatchCultureClassResultVO(0, List.of());
        }
        Set<Long> staffIds = userRoleService.staffUserIds();
        List<ClazzMember> members = clazzMemberMapper.selectList(
                new LambdaQueryWrapper<ClazzMember>().eq(ClazzMember::getClazzId, id));
        java.util.Map<Long, User> byId = new java.util.LinkedHashMap<>();
        java.util.Map<String, User> byUsername = new java.util.HashMap<>();
        java.util.Map<String, User> byRealname = new java.util.HashMap<>();
        Set<String> ambiguousRealnames = new java.util.HashSet<>();
        for (ClazzMember m : members) {
            if (staffIds.contains(m.getUserId())) {
                continue;
            }
            User u = userMapper.selectById(m.getUserId());
            if (u == null) {
                continue;
            }
            byId.put(u.getId(), u);
            if (u.getUsername() != null && !u.getUsername().isBlank()) {
                byUsername.put(u.getUsername().toLowerCase(java.util.Locale.ROOT), u);
            }
            if (u.getRealname() != null && !u.getRealname().isBlank()) {
                String rn = u.getRealname().strip();
                if (byRealname.containsKey(rn)) {
                    ambiguousRealnames.add(rn);
                } else {
                    byRealname.put(rn, u);
                }
            }
        }
        int updated = 0;
        List<String> skipped = new ArrayList<>();
        for (BatchCultureClassItem item : items) {
            if (item == null) continue;
            String label = item.userId() != null ? String.valueOf(item.userId())
                    : (item.key() == null ? "" : item.key().strip());
            String value;
            try {
                value = AccountValidator.normalizeCultureClass(item.cultureClass());
            } catch (IllegalArgumentException e) {
                skipped.add((label.isEmpty() ? "空行" : label) + "：" + e.getMessage());
                continue;
            }
            User target = null;
            if (item.userId() != null) {
                if (staffIds.contains(item.userId())) {
                    skipped.add(label + "：教师/管理员无需设置文化课班级");
                    continue;
                }
                target = byId.get(item.userId());
            } else {
                String key = item.key() == null ? "" : item.key().strip();
                if (key.isEmpty()) {
                    skipped.add("缺少用户名或姓名");
                    continue;
                }
                target = byUsername.get(key.toLowerCase(java.util.Locale.ROOT));
                if (target == null) {
                    if (ambiguousRealnames.contains(key)) {
                        skipped.add(key + "：本班存在重名学生，请改用用户名或用户 ID");
                        continue;
                    }
                    target = byRealname.get(key);
                }
                if (target == null && key.matches("\\d+")) {
                    try {
                        long uid = Long.parseLong(key);
                        if (staffIds.contains(uid)) {
                            skipped.add(key + "：教师/管理员无需设置文化课班级");
                            continue;
                        }
                        target = byId.get(uid);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (target == null) {
                skipped.add(label + "：未在本班学生中找到");
                continue;
            }
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getId, target.getId())
                    .set(User::getCultureClass, value));
            target.setCultureClass(value);
            updated++;
        }
        AuditContext.put("clazzId", id);
        AuditContext.put("updated", updated);
        AuditContext.put("skippedCount", skipped.size());
        return new BatchCultureClassResultVO(updated, skipped);
    }

    /** 移除成员（教师/管理员）；学生也可由本人移除（等价退出）。 */
    @Audit(action = "clazz.member.remove", targetType = "clazz", idArg = 0)
    @Transactional
    public void removeMember(Long id, Long userId) {
        CurrentUser cu = AuthUtils.requireUser();
        Clazz clazz = requireClazz(id);
        if (PermissionService.viewStaff(cu, PermKeys.CLAZZ_VIEW_STAFF)) {
            assertCanWrite(clazz, cu);
        } else if (!userId.equals(cu.id())) {
            throw new AccessDeniedException("无权移除其他成员");
        }
        clazzMemberMapper.delete(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, id)
                .eq(ClazzMember::getUserId, userId));
    }

    /** 成员本人退出班级。 */
    @Audit(action = "clazz.leave", targetType = "clazz", idArg = 0)
    @Transactional
    public void leave(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Clazz clazz = requireClazz(id);
        clazzMemberMapper.delete(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, id)
                .eq(ClazzMember::getUserId, cu.id()));
    }

    /**
     * 名册侧：把「学生」重新分配到某个教学班（阶段96；仅学生可调，教师/管理员不得调）。
     *
     * <ul>
     *   <li>{@code clazzId == null}：清空 —— 移出该用户的<b>所有</b>班；</li>
     *   <li>{@code clazzId > 0}：移出其它班后加入目标班（保证「学生唯一班」不变量）；</li>
     *   <li>已在目标班：幂等，不改动。</li>
     * </ul>
     *
     * <p>仅操作 {@code clazz_member}；调用方负责「教师/管理员身份不得在名册改班」的身份校验。</p>
     *
     * @return 更新后该用户所属班级 id 列表
     */
    @Transactional
    public List<Long> reassignStudentClazz(Long userId, Long clazzId) {
        if (userId == null) {
            throw new IllegalArgumentException("用户 id 不能为空");
        }
        if (clazzId == null) {
            clazzMemberMapper.delete(new LambdaQueryWrapper<ClazzMember>()
                    .eq(ClazzMember::getUserId, userId));
            return List.of();
        }
        Clazz target = requireClazz(clazzId);
        User user = userMapper.selectById(userId);
        if (user == null || !target.getCampusId().equals(user.getCampusId())) {
            throw new IllegalArgumentException("用户与教学班必须属于同一校区");
        }
        if (!isMember(clazzId, userId)) {
            // 学生唯一班：先移出其它所有班，再加入目标班
            clazzMemberMapper.delete(new LambdaQueryWrapper<ClazzMember>()
                    .eq(ClazzMember::getUserId, userId)
                    .ne(ClazzMember::getClazzId, clazzId));
            addMemberQuietly(clazzId, userId);
        }
        return memberClazzIds(userId);
    }

    // ------------------------------------------------------------------
    // 供训练题单/比赛复用的成员判定
    // ------------------------------------------------------------------

    /** 判断用户是否属于某班级。 */
    public boolean isMember(Long clazzId, Long userId) {
        if (clazzId == null || userId == null) {
            return false;
        }
        Long count = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId)
                .eq(ClazzMember::getUserId, userId));
        return count != null && count > 0;
    }

    /** 某班级的全部成员用户 id。 */
    public List<Long> memberUserIds(Long clazzId) {
        if (clazzId == null) {
            return List.of();
        }
        return clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                        .eq(ClazzMember::getClazzId, clazzId))
                .stream().map(ClazzMember::getUserId).toList();
    }

    /**
     * 某班级的<b>学生</b>用户 id（排除教师 / 管理员）。
     *
     * <p>阶段 68 起 {@code clazz_member} 不再区分角色，教师 / 管理员也在成员表中；训练模块等
     * 「按班取学生名单」的场景必须排除持 {@code identity.teacher} / {@code identity.admin} 的用户，
     * 否则教师会被当成学生。此方法<b>不改动</b> {@link #memberUserIds(Long)} 的语义（全部成员含教师）。</p>
     *
     * <p>顺序与 {@link #memberUserIds(Long)} 完全一致（仅做过滤，不重排）；{@code clazzId} 为空
     * 或 staff 集合为空时分别返回空列表 / 等价于 {@link #memberUserIds(Long)}。</p>
     */
    public List<Long> studentUserIds(Long clazzId) {
        List<Long> members = memberUserIds(clazzId);
        if (members.isEmpty()) {
            return members;
        }
        Set<Long> staff = userRoleService.staffUserIds();
        if (staff == null || staff.isEmpty()) {
            return members;
        }
        List<Long> out = new ArrayList<>(members.size());
        for (Long uid : members) {
            if (uid != null && !staff.contains(uid)) {
                out.add(uid);
            }
        }
        return out;
    }

    /** 某用户加入的全部班级 id。 */
    public List<Long> memberClazzIds(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                        .eq(ClazzMember::getUserId, userId))
                .stream().map(ClazzMember::getClazzId).toList();
    }

    /**
     * 按名称查<b>未删除</b>的班级 id（名称先 trim；找不到 / 名称为空 → null）。
     *
     * <p>供批量导入 / 管理员添加用户时把「班级文本」匹配成班级 id 使用：
     * 匹配不上返回 null（调用方按「忽略该字段」处理，不整行失败）。同名多班时取 id 最小者。</p>
     */
    public Long findIdByName(String name) {
        return findIdByName(name, null, null);
    }

    public Long findIdByName(String name, Long campusId, Long gradeId) {
        if (name == null) {
            return null;
        }
        String v = name.trim();
        if (v.isEmpty()) {
            return null;
        }
        Clazz c = clazzMapper.selectOne(new LambdaQueryWrapper<Clazz>()
                .eq(Clazz::getName, v)
                .eq(campusId != null, Clazz::getCampusId, campusId)
                .eq(gradeId != null, Clazz::getGradeId, gradeId)
                .eq(Clazz::getDeleted, false)
                .orderByAsc(Clazz::getId)
                .last("LIMIT 1"));
        return c == null ? null : c.getId();
    }

    // ------------------------------------------------------------------
    // 班级功能开关（阶段68）
    // ------------------------------------------------------------------

    /**
     * 读取某班的功能开关（需班级写权限：班主任或管理员）。
     */
    public Map<String, Boolean> getFeatures(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_MEMBER, "仅教师或管理员可执行该操作");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);
        return clazzFeatureService.clazzFeatures(id);
    }

    @Audit(action = "clazz.features.update", targetType = "clazz", idArg = 0)
    @Transactional
    public Map<String, Boolean> updateFeatures(Long id, Map<String, Boolean> values) {
        Clazz clazz = requireFeatureWrite(id);
        if (values != null && values.entrySet().stream().anyMatch(entry ->
                entry.getKey() != null && ClazzFeatureService.FEATURE_AI.equals(entry.getKey().trim())
                        && Boolean.TRUE.equals(entry.getValue()))) {
            validateAnswerTeacher(clazz, clazz.getAiTeacherId(), true);
        }
        return saveFeatures(id, values);
    }

    public record FeatureSettings(Map<String, Boolean> features, Long aiTeacherId) {}

    public FeatureSettings getFeatureSettings(Long id) {
        Clazz clazz = requireFeatureWrite(id);
        return new FeatureSettings(clazzFeatureService.clazzFeatures(id), clazz.getAiTeacherId());
    }

    /** 在同一事务中设置开关和答疑教师。 */
    @Audit(action = "clazz.features.update", targetType = "clazz", idArg = 0)
    @Transactional
    public FeatureSettings updateFeatureSettings(Long id, FeatureSettings settings) {
        Clazz clazz = requireFeatureWrite(id);
        Map<String, Boolean> values = saveFeatures(id, settings.features());
        Long teacherId = settings.aiTeacherId();
        validateAnswerTeacher(clazz, teacherId, Boolean.TRUE.equals(values.get(ClazzFeatureService.FEATURE_AI)));
        if (!java.util.Objects.equals(teacherId, clazz.getAiTeacherId())) {
            clazzMapper.update(null, new LambdaUpdateWrapper<Clazz>().eq(Clazz::getId, id)
                    .set(Clazz::getAiTeacherId, teacherId));
        }
        AuditContext.put("aiTeacherId", teacherId);
        return new FeatureSettings(values, teacherId);
    }

    private Clazz requireFeatureWrite(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_MEMBER, "仅教师或管理员可执行该操作");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);
        return clazz;
    }

    private void validateAnswerTeacher(Clazz clazz, Long teacherId, boolean enabled) {
        if (teacherId == null) {
            if (enabled) throw new IllegalArgumentException("开启 AI 答疑时请选择答疑教师");
            return;
        }
        User teacher = userMapper.selectById(teacherId);
        boolean owner = teacherId.equals(clazz.getOwnerId());
        if (teacher == null || !userRoleService.staffUserIds().contains(teacherId)
                || (!owner && (!java.util.Objects.equals(clazz.getCampusId(), teacher.getCampusId())
                    || !isMember(clazz.getId(), teacherId)))) {
            throw new IllegalArgumentException("请选择班主任或本班任课教师作为答疑教师");
        }
    }

    private Map<String, Boolean> saveFeatures(Long id, Map<String, Boolean> values) {
        AuditContext.put("clazzId", id);
        AuditContext.put("features", values);
        return clazzFeatureService.updateClazzFeatures(id, values);
    }

    // ------------------------------------------------------------------
    // 权限辅助
    // ------------------------------------------------------------------

    void requireMemberManager(Long id) {
        CurrentUser user = PermissionService.require(PermKeys.CLAZZ_MEMBER, "仅教师或管理员可执行该操作");
        assertCanWrite(requireClazz(id), user);
    }

    private Clazz requireClazz(Long id) {
        Clazz clazz = clazzMapper.selectById(id);
        if (clazz == null || Boolean.TRUE.equals(clazz.getDeleted())) {
            throw new ResourceNotFoundException("班级不存在: id=" + id);
        }
        return clazz;
    }

    // ------------------------------------------------------------------
    // 上课时间（class_schedule）
    // ------------------------------------------------------------------

    private static final String[] DAY_LABELS = {"", "周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    /** 读取班级上课时间（按星期 / 开始时间排序）。 */
    public List<ClassScheduleVO> listSchedules(Long clazzId) {
        List<ClassSchedule> rows = classScheduleMapper.selectList(new LambdaQueryWrapper<ClassSchedule>()
                .eq(ClassSchedule::getClassId, clazzId)
                .orderByAsc(ClassSchedule::getDayOfWeek)
                .orderByAsc(ClassSchedule::getStartTime));
        List<ClassScheduleVO> out = new ArrayList<>();
        for (ClassSchedule s : rows) {
            out.add(toScheduleVO(s));
        }
        return out;
    }

    /** 整体替换班级上课时间（教师仅自己的班，管理员任意）。 */
    @Audit(action = "clazz.schedule.update", targetType = "clazz", idArg = 0)
    @Transactional
    public List<ClassScheduleVO> saveSchedules(Long id, List<ClassScheduleSaveItem> items) {
        CurrentUser cu = PermissionService.require(PermKeys.CLAZZ_EDIT_OWN, "仅教师或管理员可执行该操作");
        Clazz clazz = requireClazz(id);
        assertCanWrite(clazz, cu);

        classScheduleMapper.delete(new LambdaQueryWrapper<ClassSchedule>()
                .eq(ClassSchedule::getClassId, id));
        if (items != null) {
            for (ClassScheduleSaveItem it : items) {
                if (it == null || it.getDayOfWeek() == null) {
                    continue;
                }
                int dow = it.getDayOfWeek();
                if (dow < 1 || dow > 7) {
                    throw new IllegalArgumentException("星期取值须在 1~7 之间");
                }
                String start = normalizeTime(it.getStartTime());
                String end = normalizeTime(it.getEndTime());
                if (start == null || end == null) {
                    throw new IllegalArgumentException("上课时间不能为空（格式 HH:mm）");
                }
                if (start.compareTo(end) >= 0) {
                    throw new IllegalArgumentException("开始时间须早于结束时间");
                }
                ClassSchedule s = new ClassSchedule();
                s.setClassId(id);
                s.setDayOfWeek(dow);
                s.setStartTime(start);
                s.setEndTime(end);
                s.setCreatedAt(OffsetDateTime.now());
                s.setUpdatedAt(OffsetDateTime.now());
                classScheduleMapper.insert(s);
            }
        }
        clazz.setUpdatedAt(OffsetDateTime.now());
        clazzMapper.updateById(clazz);
        return listSchedules(id);
    }

    private static ClassScheduleVO toScheduleVO(ClassSchedule s) {
        ClassScheduleVO vo = new ClassScheduleVO();
        vo.setId(s.getId());
        vo.setDayOfWeek(s.getDayOfWeek());
        int d = s.getDayOfWeek() == null ? 0 : s.getDayOfWeek();
        vo.setDayLabel(d >= 1 && d <= 7 ? DAY_LABELS[d] : "");
        vo.setStartTime(s.getStartTime());
        vo.setEndTime(s.getEndTime());
        return vo;
    }

    /** 规整 "H:mm" / "HH:mm" / "HH:mm:ss" → "HH:mm"；非法返回 null。 */
    static String normalizeTime(String t) {
        if (t == null) {
            return null;
        }
        String s = t.trim();
        if (s.isEmpty()) {
            return null;
        }
        String[] parts = s.split(":");
        if (parts.length < 2) {
            return null;
        }
        try {
            int h = Integer.parseInt(parts[0].trim());
            int m = Integer.parseInt(parts[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) {
                return null;
            }
            return String.format("%02d:%02d", h, m);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 校验当前用户可见（创建者 / 管理员 / 班内成员），返回班级。 */
    public Clazz requireVisible(Long id) {
        Clazz clazz = requireClazz(id);
        CurrentUser cu = AuthUtils.requireUser();
        if (PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY) && withinCampus(cu, clazz)) {
            return clazz;
        }
        if (clazz.getOwnerId() != null && clazz.getOwnerId().equals(cu.id())) {
            return clazz;
        }
        if (isMember(id, cu.id())) {
            return clazz;
        }
        throw new ResourceNotFoundException("班级不存在: id=" + id);
    }

    /** 校区内可见 / 可写：校级（clazz.edit.school）或同校区。 */
    private boolean withinCampus(CurrentUser cu, Clazz clazz) {
        if (campusScope.canCross(cu, PermKeys.CLAZZ_EDIT_SCHOOL)) {
            return true;
        }
        Long own = campusScope.campusIdOf(cu);
        return own != null && own.equals(clazz.getCampusId());
    }

    private void assertCanWrite(Clazz clazz, CurrentUser cu) {
        if (PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY) && withinCampus(cu, clazz)) {
            return;
        }
        if (clazz.getOwnerId() != null && clazz.getOwnerId().equals(cu.id())
                && PermissionService.has(cu, PermKeys.CLAZZ_EDIT_OWN)) {
            return;
        }
        throw new AccessDeniedException("仅班级创建者或管理员可执行该操作");
    }

    private void addMemberQuietly(Long clazzId, Long userId) {
        ClazzMember existing = clazzMemberMapper.selectOne(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId)
                .eq(ClazzMember::getUserId, userId));
        if (existing != null) {
            return;
        }
        ClazzMember m = new ClazzMember();
        m.setClazzId(clazzId);
        m.setUserId(userId);
        // 阶段68：clazz_member.role 弃用——不知写角色，由 DB 默认值落库，身份一律按身份权限点判定。
        m.setJoinedAt(OffsetDateTime.now());
        clazzMemberMapper.insert(m);
    }

    /**
     * 学生「唯一班」校验：若该学生已在其他（未删除）班 → 400 并提示班名。
     *
     * <p>仅对学生调用（教师/管理员不调）。</p>
     */
    private void assertStudentSingleClass(Long userId, Long targetClazzId) {
        List<Long> otherClazzIds = clazzMemberMapper.selectList(
                        new LambdaQueryWrapper<ClazzMember>()
                                .eq(ClazzMember::getUserId, userId)
                                .ne(ClazzMember::getClazzId, targetClazzId))
                .stream().map(ClazzMember::getClazzId).filter(java.util.Objects::nonNull).distinct().toList();
        if (otherClazzIds.isEmpty()) {
            return;
        }
        List<Clazz> others = clazzMapper.selectList(new LambdaQueryWrapper<Clazz>()
                .in(Clazz::getId, otherClazzIds)
                .eq(Clazz::getDeleted, false));
        if (!others.isEmpty()) {
            throw new IllegalArgumentException(
                    "该学生已在「" + others.get(0).getName() + "」，请先移出该班后再加入");
        }
    }

    /**
     * 班级的「任课教师」用户名列表：仅取<b>班内成员</b>中持身份权限点的教师/管理员（去重保序）。
     *
     * <p>创建者不再特判计入——创建者需确实作为成员在班内才显示（口径：创建者不强制为成员）。</p>
     */
    private List<ClazzListItemVO.Teacher> teachersOf(Clazz clazz, Set<Long> staffIds) {
        List<ClazzListItemVO.Teacher> out = new ArrayList<>();
        for (ClazzMember m : clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazz.getId()))) {
            if (m.getUserId() == null || !staffIds.contains(m.getUserId())) {
                continue;
            }
            User u = userMapper.selectById(m.getUserId());
            if (u != null) {
                out.add(new ClazzListItemVO.Teacher(u.getId(), u.getUsername()));
            }
        }
        return out;
    }

    private int countMembers(Long clazzId) {
        Long c = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId));
        return c == null ? 0 : c.intValue();
    }

    /**
     * 当前用户在班内角色标签：owner / teacher / student；非成员为 null。
     *
     * <p>阶段68：teacher 按身份权限点（staffIds）判定，不再读 {@code clazz_member.role}。</p>
     */
    private String myRoleLabel(Clazz clazz, CurrentUser cu, Set<Long> staffIds) {
        if (clazz.getOwnerId() != null && clazz.getOwnerId().equals(cu.id())) {
            return "owner";
        }
        if (!isMember(clazz.getId(), cu.id())) {
            return null;
        }
        return staffIds.contains(cu.id()) ? "teacher" : "student";
    }


    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static ClazzPageVO emptyPage(long page, long size) {
        ClazzPageVO vo = new ClazzPageVO();
        vo.setTotal(0);
        vo.setPage(page);
        vo.setSize(size);
        return vo;
    }
}
