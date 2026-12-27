package com.ojtime.web.promotion;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.grade.entity.Grade;
import com.ojtime.web.grade.mapper.GradeMapper;
import com.ojtime.web.promotion.dto.PromotionPlanVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.UserRoleService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 学年末「新的学年」升年级服务（阶段99）。
 *
 * <p>语义（按年级字典 {@code sort} 升序「升一档」）：</p>
 * <ul>
 *   <li><b>所有持启用年级的用户（含学生、教师、管理员、站点所有者）</b>（{@code users.grade_id}
 *       指向启用年级）：升到启用链中的上一档；最高档用户 → <b>毕业</b>（清空 {@code grade_id}
 *       + {@code grade} 文本；<b>不删除账号</b>）。无年级的用户（教师/管理员通常无年级）不参与，
 *       自然不动；教师/管理员只要<b>有</b>年级即随档升迁。</li>
 *   <li><b>毕业清班</b>：仅<b>学生</b>移出所有教学班；教师/管理员（可多班）毕业时班级 <b>保留</b>
 *       （阶段98 口径：学生改年级清班，教师/管理员不受影响）。</li>
 *   <li><b>教学班</b>（{@code clazz.grade_id}）：grade_id 升一档，并同步把班名<b>开头</b>的年级名
 *       替换为新年级名；班名不以年级名开头则只改 grade_id 不改名。最高档班级 → 软删（{@code deleted=true}）。</li>
 *   <li>仅处理<b>启用中</b>的年级；停用/无效年级下的学生与班级一律跳过（预览列出）。</li>
 * </ul>
 *
 * <p><b>断档守卫</b>（命中即阻断执行，{@code executable=false}）：</p>
 * <ol>
 *   <li>启用中的年级少于 2 个；</li>
 *   <li>年级字典存在重复的 {@code sort}（排序不确定）；</li>
 *   <li>启用链相邻两档之间夹着「未启用／已缺」的年级（跳档）；</li>
 *   <li>启用链的最高档之上仍有「未启用」的年级（最高档未启用，毕业判定不可靠）。</li>
 * </ol>
 *
 * <p>全程单事务：preview 只读；apply 先重算再落库，任一步失败整体回滚。</p>
 */
@Service
public class GradePromotionService {

    private static final int BATCH = 500;

    private final GradeMapper gradeMapper;
    private final UserMapper userMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final ClazzService clazzService;
    private final UserRoleService userRoleService;

    public GradePromotionService(GradeMapper gradeMapper,
                                 UserMapper userMapper,
                                 ClazzMapper clazzMapper,
                                 ClazzMemberMapper clazzMemberMapper,
                                 ClazzService clazzService,
                                 UserRoleService userRoleService) {
        this.gradeMapper = gradeMapper;
        this.userMapper = userMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.clazzService = clazzService;
        this.userRoleService = userRoleService;
    }

    // ------------------------------------------------------------------
    // 对外
    // ------------------------------------------------------------------

    /** 预览（只读）。需 identity.admin（管理员）。不传校区 = 全部校区。 */
    public PromotionPlanVO preview() {
        return preview(null);
    }

    /** 预览（只读），每次仅处理一个校区。 */
    public PromotionPlanVO preview(Long campusId) {
        PermissionService.require(PermKeys.IDENTITY_ADMIN, "仅管理员可执行学年升级");
        return compute(requireCampus(campusId)).vo;
    }

    /** 执行升年级（单事务）。需 identity.admin（管理员）。 */
    @Audit(action = "grade.promotion.apply", targetType = "grade")
    @Transactional
    public PromotionPlanVO apply() {
        return apply(null);
    }

    /** 执行升年级（单事务），每次仅处理一个校区。 */
    @Audit(action = "grade.promotion.apply", targetType = "grade")
    @Transactional
    public PromotionPlanVO apply(Long campusId) {
        PermissionService.require(PermKeys.IDENTITY_ADMIN, "仅管理员可执行学年升级");
        Computed comp = compute(requireCampus(campusId));
        if (!comp.vo.isExecutable()) {
            String msg = comp.vo.getBlockers().isEmpty()
                    ? "存在阻断项，无法执行学年升级" : String.join("；", comp.vo.getBlockers());
            throw new IllegalArgumentException(msg);
        }
        doExecute(comp);
        comp.vo.setApplied(true);
        return comp.vo;
    }

    // ------------------------------------------------------------------
    // 计算
    // ------------------------------------------------------------------

    private Long requireCampus(Long campusId) {
        if (campusId == null || campusId <= 0) {
            throw new IllegalArgumentException("请选择要升年级的校区");
        }
        return campusId;
    }

    private Computed compute(Long campusId) {
        PromotionPlanVO plan = new PromotionPlanVO();
        plan.setGeneratedAt(OffsetDateTime.now());
        Computed comp = new Computed();
        comp.vo = plan;

        LambdaQueryWrapper<Grade> gradeQw = new LambdaQueryWrapper<Grade>()
                .orderByAsc(Grade::getSort).orderByAsc(Grade::getId);
        gradeQw.eq(Grade::getCampusId, campusId);
        List<Grade> all = gradeMapper.selectList(gradeQw);
        List<Grade> enabled = new ArrayList<>();
        for (Grade g : all) {
            if (Boolean.TRUE.equals(g.getEnabled())) {
                enabled.add(g);
            }
        }

        // ---- 断档守卫 ----
        List<String> blockers = plan.getBlockers();
        if (enabled.size() < 2) {
            blockers.add("启用中的年级少于 2 个，无法执行升年级");
        }
        Set<Integer> seenSort = new HashSet<>();
        for (Grade g : all) {
            int s = sortOf(g);
            if (!seenSort.add(s)) {
                blockers.add("年级字典存在重复的排序值(sort=" + s + ")，排序不确定，请先修正排序");
                break;
            }
        }
        boolean holeAdded = false;
        for (int i = 0; i + 1 < enabled.size(); i++) {
            int sa = sortOf(enabled.get(i));
            int sb = sortOf(enabled.get(i + 1));
            if (!holeAdded) {
                for (Grade h : all) {
                    int sh = sortOf(h);
                    if (sh > sa && sh < sb) {
                        blockers.add("年级字典存在断档：「" + h.getName() + "」(sort=" + sh
                                + ") 位于「" + enabled.get(i).getName() + "」与「"
                                + enabled.get(i + 1).getName() + "」之间，但未参与启用链");
                        holeAdded = true;
                        break;
                    }
                }
            }
        }
        int topSort = enabled.isEmpty() ? Integer.MIN_VALUE : sortOf(enabled.get(enabled.size() - 1));
        for (Grade h : all) {
            if (!Boolean.TRUE.equals(h.getEnabled()) && sortOf(h) >= topSort) {
                blockers.add("启用链的最高档「" + (enabled.isEmpty() ? "-" : enabled.get(enabled.size() - 1).getName())
                        + "」之上仍有未启用年级「" + h.getName() + "」，最高档未启用，毕业判定不可靠");
                break;
            }
        }
        dedupe(blockers);

        // ---- 未启用年级提示 ----
        for (Grade g : all) {
            if (!Boolean.TRUE.equals(g.getEnabled())) {
                plan.getWarnings().add("年级「" + g.getName() + "」已停用，其下学生与班级将跳过不升级");
            }
        }

        if (enabled.size() < 2) {
            // 无法构造升级链，直接返回阻断结果
            return comp;
        }

        // 启用链索引
        Map<Long, Integer> idxByGrade = new HashMap<>();
        for (int i = 0; i < enabled.size(); i++) {
            idxByGrade.put(enabled.get(i).getId(), i);
        }
        int lastIdx = enabled.size() - 1;

        // ---- 用户（学生 / 教师 / 管理员 / 所有者：凡持启用年级者一律升档）----
        // 口径（阶段99 修订）：升级范围 = 所有持启用年级的用户（含教师/管理员），不再按身份跳过；
        // 无年级的用户（教师/管理员通常无年级）自然不在列表内、不参与。
        // staffIds 仅用于毕业阶段的「清班豁免」：教师/管理员（可多班）毕业时班级保留。
        Set<Long> staffIds = userRoleService.staffUserIds();
        comp.staffIds = staffIds;
        LambdaQueryWrapper<User> userQw = new LambdaQueryWrapper<User>().isNotNull(User::getGradeId);
        userQw.eq(User::getCampusId, campusId);
        List<User> users = userMapper.selectList(userQw);
        // 每档待升级用户 id
        Map<Integer, List<Long>> promoteByIdx = new LinkedHashMap<>();
        List<Long> graduateIds = new ArrayList<>();
        for (User u : users) {
            Long gid = u.getGradeId();
            Integer idx = idxByGrade.get(gid);
            if (idx == null) {
                plan.getSkipped().add(skip("STUDENT", u.getId(), u.getUsername(),
                        "年级(id=" + gid + ")不在启用链（可能已停用/无效）"));
                continue;
            }
            if (idx == lastIdx) {
                graduateIds.add(u.getId());
            } else {
                promoteByIdx.computeIfAbsent(idx, k -> new ArrayList<>()).add(u.getId());
            }
        }

        // 每档 step
        for (int i = 0; i < lastIdx; i++) {
            Grade from = enabled.get(i);
            Grade to = enabled.get(i + 1);
            PromotionPlanVO.GradeStepVO st = new PromotionPlanVO.GradeStepVO();
            st.setFromGradeId(from.getId());
            st.setFromName(from.getName());
            st.setToGradeId(to.getId());
            st.setToName(to.getName());
            st.setKind("PROMOTE");
            st.setStudentCount(promoteByIdx.getOrDefault(i, List.of()).size());
            plan.getGradeSteps().add(st);
        }
        for (int i = 0; i < lastIdx; i++) {
            comp.promoteIds.put(enabled.get(i).getId(), promoteByIdx.getOrDefault(i, List.of()));
        }

        PromotionPlanVO.GradeStepVO grad = new PromotionPlanVO.GradeStepVO();
        Grade top = enabled.get(lastIdx);
        grad.setFromGradeId(top.getId());
        grad.setFromName(top.getName());
        grad.setToGradeId(null);
        grad.setToName(null);
        grad.setKind("GRADUATE");
        grad.setStudentCount(graduateIds.size());
        plan.setGraduation(grad);
        comp.graduateIds.addAll(graduateIds);

        int promoted = 0;
        for (List<Long> ids : promoteByIdx.values()) {
            promoted += ids.size();
        }
        plan.setPromotedStudents(promoted + graduateIds.size());
        plan.setGraduatedStudents(graduateIds.size());

        // ---- 教学班 ----
        LambdaQueryWrapper<Clazz> clazzQw = new LambdaQueryWrapper<Clazz>();
        clazzQw.eq(Clazz::getCampusId, campusId);
        List<Clazz> clazzes = clazzMapper.selectList(clazzQw
                .eq(Clazz::getDeleted, false)
                .last(ClazzMapper.DISPLAY_ORDER));
        int renamed = 0, softDeleted = 0;
        for (Clazz c : clazzes) {
            Long gid = c.getGradeId();
            if (gid == null) {
                plan.getSkipped().add(skip("CLAZZ", c.getId(), c.getName(), "无年级，跳过"));
                continue;
            }
            Integer idx = idxByGrade.get(gid);
            if (idx == null) {
                plan.getSkipped().add(skip("CLAZZ", c.getId(), c.getName(),
                        "年级(id=" + gid + ")不在启用链（可能已停用/无效），跳过"));
                continue;
            }
            long members = countMembers(c.getId());
            if (idx == lastIdx) {
                PromotionPlanVO.ClazzChangeVO ch = new PromotionPlanVO.ClazzChangeVO();
                ch.setClazzId(c.getId());
                ch.setOldName(c.getName());
                ch.setNewName(null);
                ch.setOldGradeId(gid);
                ch.setNewGradeId(null);
                ch.setRenamed(false);
                ch.setMemberCount(members);
                plan.getClazzSoftDeletes().add(ch);
                softDeleted++;
                continue;
            }
            Grade from = enabled.get(idx);
            Grade to = enabled.get(idx + 1);
            PromotionPlanVO.ClazzChangeVO ch = new PromotionPlanVO.ClazzChangeVO();
            ch.setClazzId(c.getId());
            ch.setOldName(c.getName());
            ch.setOldGradeId(gid);
            ch.setNewGradeId(to.getId());
            ch.setMemberCount(members);
            String name = c.getName();
            String newName = name;
            boolean didRename = false;
            String prefix = from.getName();
            if (name != null && prefix != null && !prefix.isEmpty() && name.startsWith(prefix)) {
                newName = to.getName() + name.substring(prefix.length());
                didRename = true;
            }
            ch.setNewName(newName);
            ch.setRenamed(didRename);
            if (!didRename) {
                plan.getWarnings().add("教学班「" + name + "」不以年级名「" + prefix
                        + "」开头，只升 grade_id 不改班名");
            }
            plan.getClazzChanges().add(ch);
            renamed++;
        }
        plan.setRenamedClazzes(renamed);
        plan.setSoftDeletedClazzes(softDeleted);

        plan.setExecutable(plan.getBlockers().isEmpty());
        return comp;
    }

    // ------------------------------------------------------------------
    // 执行
    // ------------------------------------------------------------------

    private void doExecute(Computed c) {
        PromotionPlanVO plan = c.vo;
        OffsetDateTime now = OffsetDateTime.now();

        // 1) 用户升档：按预览锁定的 id 列表执行（避免逐步重查造成「级联升档」）
        for (PromotionPlanVO.GradeStepVO st : plan.getGradeSteps()) {
            List<Long> ids = c.promoteIds.getOrDefault(st.getFromGradeId(), List.of());
            updateUserGrade(ids, st.getToGradeId(), st.getToName());
        }

        // 2) 毕业：清 grade_id + grade 文本 + 清班（保留账号）
        List<Long> gradIds = c.graduateIds;
        if (gradIds != null && !gradIds.isEmpty()) {
            updateUserGrade(gradIds, null, null);
            List<Long> studentGradIds = new ArrayList<>();
            for (Long uid : gradIds) {
                // 仅学生毕业清班与文化课班级；教师/管理员（可多班）班级保留（阶段98 口径）。
                if (c.staffIds.contains(uid)) {
                    continue;
                }
                clazzService.reassignStudentClazz(uid, null);
                studentGradIds.add(uid);
            }
            for (int i = 0; i < studentGradIds.size(); i += BATCH) {
                List<Long> chunk = studentGradIds.subList(i, Math.min(studentGradIds.size(), i + BATCH));
                userMapper.update(null, new LambdaUpdateWrapper<User>()
                        .in(User::getId, chunk)
                        .set(User::getCultureClass, null));
            }
        }

        // 3) 教学班升档 + 改名
        for (PromotionPlanVO.ClazzChangeVO ch : plan.getClazzChanges()) {
            LambdaUpdateWrapper<Clazz> uw = new LambdaUpdateWrapper<Clazz>()
                    .eq(Clazz::getId, ch.getClazzId())
                    .set(Clazz::getGradeId, ch.getNewGradeId())
                    .set(Clazz::getUpdatedAt, now);
            if (ch.isRenamed()) {
                uw.set(Clazz::getName, ch.getNewName());
            }
            clazzMapper.update(null, uw);
        }

        // 4) 最高年级教学班软删
        for (PromotionPlanVO.ClazzChangeVO ch : plan.getClazzSoftDeletes()) {
            clazzMapper.update(null, new LambdaUpdateWrapper<Clazz>()
                    .eq(Clazz::getId, ch.getClazzId())
                    .set(Clazz::getDeleted, true)
                    .set(Clazz::getUpdatedAt, now));
        }
    }

    private void updateUserGrade(List<Long> ids, Long gradeId, String gradeName) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (int i = 0; i < ids.size(); i += BATCH) {
            List<Long> chunk = ids.subList(i, Math.min(ids.size(), i + BATCH));
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .in(User::getId, chunk)
                    .set(User::getGradeId, gradeId)
                    .set(User::getGrade, gradeName));
        }
    }

    private long countMembers(Long clazzId) {
        Long c = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId));
        return c == null ? 0 : c;
    }

    private static PromotionPlanVO.SkipVO skip(String type, Long refId, String name, String reason) {
        PromotionPlanVO.SkipVO s = new PromotionPlanVO.SkipVO();
        s.setType(type);
        s.setRefId(refId);
        s.setName(name);
        s.setReason(reason);
        return s;
    }

    private static int sortOf(Grade g) {
        return g.getSort() == null ? 0 : g.getSort();
    }

    private static void dedupe(List<String> list) {
        List<String> uniq = new ArrayList<>(new LinkedHashSet<>(list));
        list.clear();
        list.addAll(uniq);
    }

    /** 内部：预览计划 + 执行所需的具体 id 列表（不对外序列化）。 */
    private static class Computed {
        PromotionPlanVO vo;
        Map<Long, List<Long>> promoteIds = new LinkedHashMap<>();
        List<Long> graduateIds = new ArrayList<>();
        /** 教师/管理员用户 id（毕业清班豁免判定用）。 */
        Set<Long> staffIds = new HashSet<>();
    }
}
