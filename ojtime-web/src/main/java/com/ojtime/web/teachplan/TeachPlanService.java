package com.ojtime.web.teachplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.taglib.entity.Tag;
import com.ojtime.web.taglib.dto.TagAliasRow;
import com.ojtime.web.taglib.mapper.TagMapper;
import com.ojtime.web.teachplan.dto.ClazzComparisonRowVO;
import com.ojtime.web.teachplan.dto.ClazzPlanComparisonStageVO;
import com.ojtime.web.teachplan.dto.ClazzPlanComparisonVO;
import com.ojtime.web.teachplan.dto.ClazzTeachPlanStageVO;
import com.ojtime.web.teachplan.dto.ClazzTeachPlanVO;
import com.ojtime.web.teachplan.dto.TeachPlanBindRequest;
import com.ojtime.web.teachplan.dto.TeachPlanCopyRequest;
import com.ojtime.web.teachplan.dto.TeachPlanCreateRequest;
import com.ojtime.web.teachplan.dto.TeachPlanImportResultVO;
import com.ojtime.web.teachplan.dto.TeachPlanImportRowVO;
import com.ojtime.web.teachplan.dto.TeachPlanSaveStagesRequest;
import com.ojtime.web.teachplan.dto.TeachPlanStageItemDTO;
import com.ojtime.web.teachplan.dto.TeachPlanStageVO;
import com.ojtime.web.teachplan.dto.TeachPlanUpdateRequest;
import com.ojtime.web.teachplan.dto.TeachPlanVO;
import com.ojtime.web.teachplan.entity.ClazzTeachPlan;
import com.ojtime.web.teachplan.entity.TeachPlan;
import com.ojtime.web.teachplan.entity.TeachPlanStage;
import com.ojtime.web.teachplan.entity.TeachStageProgress;
import com.ojtime.web.teachplan.mapper.ClazzTeachPlanMapper;
import com.ojtime.web.teachplan.mapper.TeachPlanMapper;
import com.ojtime.web.teachplan.mapper.TeachPlanStageMapper;
import com.ojtime.web.teachplan.mapper.TeachStageProgressMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 教学计划服务（155 Slice1）：计划 CRUD + 阶段整体保存 + 导入（xlsx/csv）+ 班级挂载。
 *
 * <p>权限：{@code train.manage}（教师/管理员）；站点共享计划有 train.manage 即可编辑，
 * 个人计划仅创建者 / Owner / 管理员。班级挂载额外要求「班级创建者或管理员」。</p>
 *
 * <p>本层为纯新增，不触碰既有 train 模块行为；导入复用 {@link TeachPlanImportParser}
 * （其内部复用 {@code XlsxSupport} / {@code CsvSupport}）。</p>
 */
@Service
public class TeachPlanService {

    private static final Logger log = LoggerFactory.getLogger(TeachPlanService.class);

    /** 默认阶段通过口径：AC 比例 ≥ 0.8（Slice1 只落字段与默认值，判定逻辑 Slice2）。 */
    static final String DEFAULT_PASS_RULE = "{\"type\":\"ac_ratio\",\"threshold\":0.8,\"minStudents\":1}";

    private static final int DEFAULT_LESSONS = 1;
    private static final int DEFAULT_PER_LESSON = 2;
    private static final String SCOPE_SITE = "site";
    private static final String SCOPE_TEACHER = "teacher";

    private final TeachPlanMapper planMapper;
    private final TeachPlanStageMapper stageMapper;
    private final ClazzTeachPlanMapper clazzPlanMapper;
    private final TeachStageProgressMapper progressMapper;
    private final TagMapper tagMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final UserMapper userMapper;
    private final GradeService gradeService;
    private final RoleService roleService;
    private final ObjectMapper objectMapper;

    public TeachPlanService(TeachPlanMapper planMapper,
                            TeachPlanStageMapper stageMapper,
                            ClazzTeachPlanMapper clazzPlanMapper,
                            TeachStageProgressMapper progressMapper,
                            TagMapper tagMapper,
                            ClazzMapper clazzMapper,
                            ClazzMemberMapper clazzMemberMapper,
                            UserMapper userMapper,
                            GradeService gradeService,
                            RoleService roleService,
                            ObjectMapper objectMapper) {
        this.planMapper = planMapper;
        this.stageMapper = stageMapper;
        this.clazzPlanMapper = clazzPlanMapper;
        this.progressMapper = progressMapper;
        this.tagMapper = tagMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.userMapper = userMapper;
        this.gradeService = gradeService;
        this.roleService = roleService;
        this.objectMapper = objectMapper;
    }

    // ==================================================================
    // 计划 CRUD
    // ==================================================================

    public List<TeachPlanVO> list() {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可查看教学计划");
        LambdaQueryWrapper<TeachPlan> qw = new LambdaQueryWrapper<>();
        qw.eq(TeachPlan::getDeleted, false);
        if (!isFullAccess(cu)) {
            // 站点共享 + 我创建的（个人）
            qw.and(w -> w.eq(TeachPlan::getScope, SCOPE_SITE).or().eq(TeachPlan::getOwnerId, cu.id()));
        }
        qw.orderByDesc(TeachPlan::getUpdatedAt).orderByDesc(TeachPlan::getId);
        List<TeachPlanVO> out = new ArrayList<>();
        for (TeachPlan p : planMapper.selectList(qw)) {
            out.add(toVO(p, false, cu));
        }
        return out;
    }

    public TeachPlanVO detail(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TeachPlan p = requirePlan(id);
        requireVisible(p, cu);
        return toVO(p, true, cu);
    }

    @Audit(action = "teach.plan.create", targetType = "teach_plan")
    @Transactional
    public TeachPlanVO create(TeachPlanCreateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可创建教学计划");
        if (req == null || req.getTitle() == null || req.getTitle().isBlank()) {
            throw new IllegalArgumentException("教学计划标题不能为空");
        }
        TeachPlan p = new TeachPlan();
        p.setTitle(req.getTitle().trim());
        p.setGradeId(req.getGradeId());
        p.setTerm(trimToNull(req.getTerm()));
        p.setDescription(trimToNull(req.getDescription()));
        p.setOwnerId(cu.id());
        p.setScope(normalizeScope(req.getScope()));
        p.setDeleted(false);
        p.setCreatedAt(OffsetDateTime.now());
        p.setUpdatedAt(OffsetDateTime.now());
        planMapper.insert(p);
        return toVO(p, true, cu);
    }

    @Audit(action = "teach.plan.update", targetType = "teach_plan", idArg = 0)
    @Transactional
    public TeachPlanVO update(Long id, TeachPlanUpdateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可编辑教学计划");
        TeachPlan p = requirePlan(id);
        requireEditable(p, cu);
        if (req != null) {
            if (req.getTitle() != null && !req.getTitle().isBlank()) {
                p.setTitle(req.getTitle().trim());
            }
            if (req.getGradeId() != null) {
                p.setGradeId(req.getGradeId() == 0 ? null : req.getGradeId());
            }
            if (req.getTerm() != null) {
                p.setTerm(trimToNull(req.getTerm()));
            }
            if (req.getDescription() != null) {
                p.setDescription(trimToNull(req.getDescription()));
            }
            if (req.getScope() != null && !req.getScope().isBlank()) {
                p.setScope(normalizeScope(req.getScope()));
            }
        }
        p.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(p);
        return toVO(p, true, cu);
    }

    @Audit(action = "teach.plan.delete", targetType = "teach_plan", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可删除教学计划");
        TeachPlan p = requirePlan(id);
        requireEditable(p, cu);
        Long bound = clazzPlanMapper.selectCount(new LambdaQueryWrapper<ClazzTeachPlan>()
                .eq(ClazzTeachPlan::getTeachPlanId, id));
        if (bound != null && bound > 0) {
            throw new IllegalArgumentException("该教学计划正被 " + bound + " 个班级使用，请先解绑后再删除");
        }
        p.setDeleted(true);
        p.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(p);
    }

    /** 整体保存阶段列表（新增/改/删/排序）。 */
    @Audit(action = "teach.plan.stages.save", targetType = "teach_plan", idArg = 0)
    @Transactional
    public TeachPlanVO saveStages(Long id, TeachPlanSaveStagesRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可编辑教学计划");
        TeachPlan p = requirePlan(id);
        requireEditable(p, cu);
        List<TeachPlanStageItemDTO> items = req == null ? null : req.getStages();
        applyStages(id, items);
        p.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(p);
        return toVO(p, true, cu);
    }

    /** 阶段整体落库（供 saveStages / import 复用）。 */
    private void applyStages(Long planId, List<TeachPlanStageItemDTO> items) {
        List<TeachPlanStage> existing = stagesOf(planId);
        Map<Long, TeachPlanStage> byId = new HashMap<>();
        for (TeachPlanStage s : existing) {
            byId.put(s.getId(), s);
        }
        List<TeachPlanStageItemDTO> safe = items == null ? List.of() : items;
        // 1) 先整体校验（避免改到一半才报错）
        int idx = 0;
        for (TeachPlanStageItemDTO it : safe) {
            idx++;
            if (it == null) {
                continue;
            }
            if (it.getTitle() == null || it.getTitle().isBlank()) {
                throw new IllegalArgumentException("第 " + idx + " 个阶段名称不能为空");
            }
        }
        // 2) 把现存阶段挪到临时 seq 区（负值），腾空 (plan_id, seq) 唯一约束，
        //    否则重排 / 中间插入时新旧行会在同一 seq 上冲突。
        long tmp = 0L;
        Map<Long, Long> tmpSeq = new HashMap<>();
        for (TeachPlanStage s : existing) {
            tmp--;
            s.setSeq((int) tmp);
            s.setUpdatedAt(OffsetDateTime.now());
            stageMapper.updateById(s);
            tmpSeq.put(s.getId(), tmp);
        }
        // 3) 按提交顺序写最终 seq
        int seq = 0;
        java.util.Set<Long> kept = new java.util.HashSet<>();
        for (TeachPlanStageItemDTO it : safe) {
            seq++;
            if (it == null) {
                continue;
            }
            TeachPlanStage s = it.getId() == null ? null : byId.get(it.getId());
            if (s == null) {
                s = new TeachPlanStage();
                s.setPlanId(planId);
                s.setCreatedAt(OffsetDateTime.now());
            } else {
                kept.add(s.getId());
            }
            s.setSeq(seq);
            s.setTitle(it.getTitle().trim());
            s.setObjective(trimToNull(it.getObjective()));
            s.setTagIds(writeTagIds(it.getTagIds()));
            s.setDifficultyMin(normDifficulty(it.getDifficultyMin()));
            s.setDifficultyMax(normDifficulty(it.getDifficultyMax()));
            s.setLessonCount(it.getLessonCount() == null || it.getLessonCount() < 1
                    ? DEFAULT_LESSONS : it.getLessonCount());
            s.setProblemsPerLesson(it.getProblemsPerLesson() == null || it.getProblemsPerLesson() < 1
                    ? DEFAULT_PER_LESSON : it.getProblemsPerLesson());
            s.setPassRule(blankTo(it.getPassRule(), DEFAULT_PASS_RULE));
            s.setUpdatedAt(OffsetDateTime.now());
            if (s.getId() == null) {
                stageMapper.insert(s);
            } else {
                stageMapper.updateById(s);
            }
        }
        // 4) 删除未保留的旧阶段（被训练引用则拒绝删除）
        for (TeachPlanStage old : existing) {
            if (kept.contains(old.getId())) {
                continue;
            }
            Long used = stageMapper.selectTrainPlanRefCount(old.getId());
            if (used != null && used > 0) {
                throw new IllegalArgumentException("阶段「" + old.getTitle() + "」已被训练引用，不能删除");
            }
            stageMapper.deleteById(old.getId());
        }
    }

    // ==================================================================
    // 复制 / 导出 / 多班对比（157 Slice3）
    // ==================================================================

    /** 复制一份新计划（含全部阶段），可指定新标题/学期/范围。 */
    @Audit(action = "teach.plan.copy", targetType = "teach_plan", idArg = 0)
    @Transactional
    public TeachPlanVO copy(Long id, TeachPlanCopyRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可复制教学计划");
        TeachPlan src = requirePlan(id);
        requireVisible(src, cu);

        TeachPlan p = new TeachPlan();
        String title = req == null ? null : req.getTitle();
        p.setTitle(title == null || title.isBlank() ? src.getTitle() + "（副本）" : title.trim());
        Long gradeId = req == null ? null : req.getGradeId();
        p.setGradeId(gradeId == null ? src.getGradeId() : (gradeId == 0 ? null : gradeId));
        String term = req == null ? null : req.getTerm();
        p.setTerm(term == null ? src.getTerm() : trimToNull(term));
        p.setDescription(src.getDescription());
        p.setOwnerId(cu.id());
        p.setScope(req != null && req.getScope() != null && !req.getScope().isBlank()
                ? normalizeScope(req.getScope()) : SCOPE_TEACHER);
        p.setDeleted(false);
        p.setCreatedAt(OffsetDateTime.now());
        p.setUpdatedAt(OffsetDateTime.now());
        planMapper.insert(p);

        List<TeachPlanStageItemDTO> items = new ArrayList<>();
        for (TeachPlanStage s : stagesOf(id)) {
            TeachPlanStageItemDTO it = new TeachPlanStageItemDTO();
            it.setTitle(s.getTitle());
            it.setObjective(s.getObjective());
            it.setTagIds(readTagIds(s.getTagIds()));
            it.setDifficultyMin(s.getDifficultyMin());
            it.setDifficultyMax(s.getDifficultyMax());
            it.setLessonCount(s.getLessonCount());
            it.setProblemsPerLesson(s.getProblemsPerLesson());
            it.setPassRule(s.getPassRule());
            items.add(it);
        }
        applyStages(p.getId(), items);
        return toVO(p, true, cu);
    }

    /** 导出为 xlsx（与导入模板同结构，可被导入接口原样解析回来）。 */
    @Audit(action = "teach.plan.export", targetType = "teach_plan", idArg = 0)
    public byte[] exportWorkbook(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TeachPlan p = requirePlan(id);
        requireVisible(p, cu);
        List<TeachPlanStage> stages = stagesOf(id);
        Map<Long, String> names = tagNameMap(collectTagIds(stages));
        List<Object[]> rows = new ArrayList<>();
        int seq = 0;
        for (TeachPlanStage s : stages) {
            seq++;
            List<String> tagNames = new ArrayList<>();
            for (Long tid : readTagIds(s.getTagIds())) {
                String n = names.get(tid);
                if (n != null) {
                    tagNames.add(n);
                }
            }
            rows.add(new Object[]{
                    seq,
                    s.getTitle(),
                    s.getObjective(),
                    String.join(",", tagNames),
                    s.getDifficultyMin(),
                    s.getDifficultyMax(),
                    s.getLessonCount(),
                    s.getProblemsPerLesson()
            });
        }
        return TeachPlanImportParser.export(rows);
    }

    /** 多班对比（157 Slice3）：一份教学计划被多个班级挂载时，横向对比当前阶段与阶段状态。 */
    public ClazzPlanComparisonVO clazzComparison(Long planId) {
        PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可查看多班对比");
        TeachPlan plan = requirePlan(planId);
        List<TeachPlanStage> stages = stagesOf(planId);

        ClazzPlanComparisonVO vo = new ClazzPlanComparisonVO();
        vo.setTeachPlanId(plan.getId());
        vo.setTeachPlanTitle(plan.getTitle());
        vo.setTeachPlanTerm(plan.getTerm());
        vo.setStageCount(stages.size());
        for (TeachPlanStage s : stages) {
            vo.getStages().add(new ClazzPlanComparisonVO.StageHeader(s.getSeq(), s.getTitle()));
        }

        Set<Long> staff = roleService.staffUserIds();
        List<ClazzTeachPlan> binds = clazzPlanMapper.selectList(new LambdaQueryWrapper<ClazzTeachPlan>()
                .eq(ClazzTeachPlan::getTeachPlanId, planId));
        List<ClazzComparisonRowVO> rows = new ArrayList<>();
        int count = 0;
        Map<Long, ClazzTeachPlan> bindingByClass = new HashMap<>();
        for (ClazzTeachPlan bind : binds) bindingByClass.put(bind.getClazzId(), bind);
        for (Clazz clazz : clazzMapper.selectInDisplayOrder(bindingByClass.keySet())) {
            if (Boolean.TRUE.equals(clazz.getDeleted())) {
                continue;
            }
            ClazzTeachPlan bind = bindingByClass.get(clazz.getId());
            Map<Integer, TeachStageProgress> bySeq = new HashMap<>();
            for (TeachStageProgress pr : progressMapper.selectList(new LambdaQueryWrapper<TeachStageProgress>()
                    .eq(TeachStageProgress::getClazzId, clazz.getId())
                    .eq(TeachStageProgress::getTeachPlanId, planId))) {
                bySeq.put(pr.getStageSeq(), pr);
            }

            ClazzComparisonRowVO row = new ClazzComparisonRowVO();
            row.setClazzId(clazz.getId());
            row.setClazzName(clazz.getName());
            row.setOwnerName(username(clazz.getOwnerId()));
            row.setBoundAt(bind.getBoundAt());
            row.setCurrentStageSeq(bind.getCurrentStageSeq());
            row.setTotalStudents(countStudents(clazz.getId(), staff));

            int passedStages = 0;
            for (TeachPlanStage s : stages) {
                TeachStageProgress pr = bySeq.get(s.getSeq());
                ClazzPlanComparisonStageVO sv = new ClazzPlanComparisonStageVO();
                sv.setSeq(s.getSeq());
                sv.setTitle(s.getTitle());
                String status = pr == null || pr.getStatus() == null ? "pending" : pr.getStatus();
                sv.setStatus(status);
                sv.setTrainPlanId(pr == null ? null : pr.getTrainPlanId());
                if ("passed".equals(status)) {
                    passedStages++;
                }
                row.getStatuses().add(sv);
            }
            row.setPassedStageCount(passedStages);
            row.setProgressPercent(stages.isEmpty() ? 0
                    : (int) Math.round(passedStages * 100.0 / stages.size()));
            rows.add(row);
            count++;
        }
        // 推进最快的排前面（当前阶段 desc → 已通过阶段 desc → 班级名）
        rows.sort((a, b) -> {
            int c = Integer.compare(nz(b.getCurrentStageSeq()), nz(a.getCurrentStageSeq()));
            if (c != 0) {
                return c;
            }
            c = Integer.compare(nz(b.getPassedStageCount()), nz(a.getPassedStageCount()));
            if (c != 0) {
                return c;
            }
            return String.valueOf(a.getClazzName()).compareTo(String.valueOf(b.getClazzName()));
        });
        vo.setClazzCount(count);
        vo.setClasses(rows);
        return vo;
    }

    private int countStudents(Long clazzId, Set<Long> staff) {
        int n = 0;
        for (ClazzMember m : clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId))) {
            if (m.getUserId() == null || (staff != null && staff.contains(m.getUserId()))) {
                continue;
            }
            n++;
        }
        return n;
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    // ==================================================================
    // 导入
    // ==================================================================

    /** 下载导入模板。 */
    public byte[] template() {
        PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可下载模板");
        return TeachPlanImportParser.template();
    }

    @Audit(action = "teach.plan.import", targetType = "teach_plan")
    @Transactional
    public TeachPlanImportResultVO importPlan(MultipartFile file, Long planId, String title,
                                              Long gradeId, String term, boolean dryRun) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可导入教学计划");
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传文件");
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (Exception e) {
            throw new IllegalArgumentException("读取上传文件失败: " + e.getMessage());
        }
        TeachPlanImportParser.Parsed parsed = TeachPlanImportParser.parse(data);
        TeachPlanImportResultVO out = new TeachPlanImportResultVO();
        out.setDryRun(dryRun);
        out.setCreated(false);
        if (!parsed.headerMatched) {
            out.getErrors().add("未能识别表头，请使用模板（至少含「阶段序号」「阶段名称」列）。");
            out.setTotalRows(0);
            out.setValidRows(0);
            out.setErrorRows(0);
            return out;
        }

        Map<String, Long> tagIndex = tagNameIndex();
        Map<String, Long> aliasIndex = tagAliasIndex();
        List<TeachPlanImportRowVO> rows = new ArrayList<>();
        int valid = 0;
        int errRows = 0;
        for (TeachPlanImportParser.RawRow raw : parsed.rows) {
            TeachPlanImportRowVO row = new TeachPlanImportRowVO();
            row.setLine(raw.line);
            row.setTitle(trimToNull(raw.title));
            row.setObjective(trimToNull(raw.objective));
            row.setDifficultyMin(parseInt(raw.diffMin));
            row.setDifficultyMax(parseInt(raw.diffMax));
            row.setLessonCount(parseInt(raw.lessonCount));
            row.setProblemsPerLesson(parseInt(raw.perLesson));
            Integer seq = parseInt(raw.seq);
            row.setSeq(seq);
            // 知识点 → 标签名 → 标签 id
            List<String> names = splitTags(raw.tags);
            row.setTagNames(names);
            List<Long> ids = new ArrayList<>();
            List<String> unmatched = new ArrayList<>();
            for (String nm : names) {
                Long tid = tagIndex.get(nm.toLowerCase(Locale.ROOT));
                if (tid == null) {
                    // 规范名未命中 → 回退查别名（如 DFS、回溯、BFS、STL、背包、LIS…）
                    tid = aliasIndex.get(nm.toLowerCase(Locale.ROOT));
                }
                if (tid != null) {
                    if (!ids.contains(tid)) {
                        ids.add(tid);
                    }
                } else {
                    unmatched.add(nm);
                }
            }
            row.setTagIds(ids);
            row.setTagUnmatched(unmatched);
            // 校验
            List<String> errs = new ArrayList<>();
            if (seq == null || seq < 1) {
                errs.add("阶段序号必须为正整数");
            }
            if (row.getTitle() == null) {
                errs.add("阶段名称不能为空");
            }
            checkDifficulty(row.getDifficultyMin(), "难度下界", errs);
            checkDifficulty(row.getDifficultyMax(), "难度上界", errs);
            if (row.getDifficultyMin() != null && row.getDifficultyMax() != null
                    && row.getDifficultyMin() > row.getDifficultyMax()) {
                errs.add("难度下界不能大于上界");
            }
            if (!errs.isEmpty()) {
                row.setError(String.join("；", errs));
            }
            if (!unmatched.isEmpty()) {
                row.setWarning("知识点未匹配到站内标签：" + String.join("、", unmatched));
            }
            if (row.getError() != null) {
                errRows++;
            } else {
                valid++;
            }
            rows.add(row);
        }
        out.setStages(rows);
        out.setTotalRows(rows.size());
        out.setValidRows(valid);
        out.setErrorRows(errRows);
        for (TeachPlanImportRowVO r : rows) {
            if (r.getWarning() != null) {
                out.getWarnings().add("第 " + r.getLine() + " 行：" + r.getWarning());
            }
        }

        if (errRows > 0) {
            out.getErrors().add("存在 " + errRows + " 行不合法，已全部拒绝（未写入任何数据），请修正后重试。");
            return out;
        }
        if (rows.isEmpty()) {
            out.getErrors().add("文件没有可导入的数据行。");
            return out;
        }
        if (dryRun) {
            return out;
        }

        // 落库：导入到已有计划 or 新建计划
        List<TeachPlanStageItemDTO> items = new ArrayList<>();
        for (TeachPlanImportRowVO r : rows) {
            TeachPlanStageItemDTO it = new TeachPlanStageItemDTO();
            it.setTitle(r.getTitle());
            it.setObjective(r.getObjective());
            it.setTagIds(r.getTagIds());
            it.setDifficultyMin(r.getDifficultyMin());
            it.setDifficultyMax(r.getDifficultyMax());
            it.setLessonCount(r.getLessonCount());
            it.setProblemsPerLesson(r.getProblemsPerLesson());
            it.setPassRule(DEFAULT_PASS_RULE);
            items.add(it);
        }
        if (planId != null) {
            TeachPlan p = requirePlan(planId);
            requireEditable(p, cu);
            applyStages(planId, items);
            p.setUpdatedAt(OffsetDateTime.now());
            planMapper.updateById(p);
            out.setPlanId(planId);
            out.setPlanTitle(p.getTitle());
        } else {
            TeachPlan p = new TeachPlan();
            p.setTitle(title == null || title.isBlank() ? "导入的教学计划" : title.trim());
            p.setGradeId(gradeId);
            p.setTerm(trimToNull(term));
            p.setDescription(null);
            p.setOwnerId(cu.id());
            p.setScope(SCOPE_SITE);
            p.setDeleted(false);
            p.setCreatedAt(OffsetDateTime.now());
            p.setUpdatedAt(OffsetDateTime.now());
            planMapper.insert(p);
            applyStages(p.getId(), items);
            out.setPlanId(p.getId());
            out.setPlanTitle(p.getTitle());
        }
        out.setCreated(true);
        return out;
    }

    // ==================================================================
    // 班级挂载
    // ==================================================================

    public ClazzTeachPlanVO clazzPlan(Long clazzId) {
        CurrentUser cu = AuthUtils.requireUser();
        Clazz clazz = requireVisibleClazz(clazzId, cu);
        ClazzTeachPlanVO vo = new ClazzTeachPlanVO();
        vo.setClazzId(clazz.getId());
        vo.setClazzName(clazz.getName());
        ClazzTeachPlan bind = clazzPlanMapper.selectOne(new LambdaQueryWrapper<ClazzTeachPlan>()
                .eq(ClazzTeachPlan::getClazzId, clazzId));
        if (bind == null) {
            return vo;
        }
        TeachPlan p = planMapper.selectById(bind.getTeachPlanId());
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            return vo;
        }
        vo.setTeachPlanId(p.getId());
        vo.setTeachPlanTitle(p.getTitle());
        vo.setTeachPlanTerm(p.getTerm());
        vo.setCurrentStageSeq(bind.getCurrentStageSeq());
        List<TeachPlanStage> stages = stagesOf(p.getId());
        vo.setStageCount(stages.size());
        Map<Integer, TeachStageProgress> prog = new HashMap<>();
        for (TeachStageProgress pr : progressMapper.selectList(new LambdaQueryWrapper<TeachStageProgress>()
                .eq(TeachStageProgress::getClazzId, clazzId)
                .eq(TeachStageProgress::getTeachPlanId, p.getId()))) {
            prog.put(pr.getStageSeq(), pr);
        }
        for (TeachPlanStage s : stages) {
            ClazzTeachPlanStageVO sv = new ClazzTeachPlanStageVO();
            sv.setSeq(s.getSeq());
            sv.setTitle(s.getTitle());
            sv.setObjective(s.getObjective());
            TeachStageProgress pr = prog.get(s.getSeq());
            sv.setStatus(pr == null ? "pending" : pr.getStatus());
            sv.setTrainPlanId(pr == null ? null : pr.getTrainPlanId());
            sv.setCurrent(bind.getCurrentStageSeq() != null && bind.getCurrentStageSeq().equals(s.getSeq()));
            vo.getStages().add(sv);
        }
        return vo;
    }

    @Audit(action = "clazz.teach.plan.bind", targetType = "clazz", idArg = 0)
    @Transactional
    public ClazzTeachPlanVO bindClazz(Long clazzId, TeachPlanBindRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可挂载教学计划");
        Clazz clazz = requireClazz(clazzId);
        assertCanWriteClazz(clazz, cu);
        if (req == null || req.getTeachPlanId() == null) {
            throw new IllegalArgumentException("请选择教学计划");
        }
        TeachPlan p = requirePlan(req.getTeachPlanId());
        requireVisible(p, cu);
        ClazzTeachPlan bind = clazzPlanMapper.selectOne(new LambdaQueryWrapper<ClazzTeachPlan>()
                .eq(ClazzTeachPlan::getClazzId, clazzId));
        if (bind == null) {
            bind = new ClazzTeachPlan();
            bind.setClazzId(clazzId);
            bind.setTeachPlanId(p.getId());
            // 换计划时回到第 1 阶段（一个班同时只挂一份）
            bind.setCurrentStageSeq(1);
            bind.setBoundAt(OffsetDateTime.now());
            bind.setUpdatedAt(OffsetDateTime.now());
            clazzPlanMapper.insert(bind);
        } else {
            bind.setTeachPlanId(p.getId());
            bind.setCurrentStageSeq(1);
            bind.setUpdatedAt(OffsetDateTime.now());
            clazzPlanMapper.updateById(bind);
        }
        return clazzPlan(clazzId);
    }

    @Audit(action = "clazz.teach.plan.unbind", targetType = "clazz", idArg = 0)
    @Transactional
    public void unbindClazz(Long clazzId) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可解绑教学计划");
        Clazz clazz = requireClazz(clazzId);
        assertCanWriteClazz(clazz, cu);
        clazzPlanMapper.delete(new LambdaQueryWrapper<ClazzTeachPlan>()
                .eq(ClazzTeachPlan::getClazzId, clazzId));
    }

    // ==================================================================
    // 视图 / 校验 / 工具
    // ==================================================================

    private TeachPlanVO toVO(TeachPlan p, boolean withStages, CurrentUser cu) {
        TeachPlanVO vo = new TeachPlanVO();
        vo.setId(p.getId());
        vo.setTitle(p.getTitle());
        vo.setGradeId(p.getGradeId());
        vo.setGradeName(p.getGradeId() == null ? null : gradeService.nameOf(p.getGradeId()));
        vo.setTerm(p.getTerm());
        vo.setDescription(p.getDescription());
        vo.setOwnerId(p.getOwnerId());
        vo.setOwnerName(username(p.getOwnerId()));
        vo.setScope(p.getScope());
        vo.setEditable(canEdit(p, cu));
        List<TeachPlanStage> stages = stagesOf(p.getId());
        vo.setStageCount(stages.size());
        if (withStages) {
            Map<Long, String> names = tagNameMap(collectTagIds(stages));
            for (TeachPlanStage s : stages) {
                vo.getStages().add(toStageVO(s, names));
            }
        }
        vo.setCreatedAt(p.getCreatedAt());
        vo.setUpdatedAt(p.getUpdatedAt());
        return vo;
    }

    private TeachPlanStageVO toStageVO(TeachPlanStage s, Map<Long, String> names) {
        TeachPlanStageVO vo = new TeachPlanStageVO();
        vo.setId(s.getId());
        vo.setSeq(s.getSeq());
        vo.setTitle(s.getTitle());
        vo.setObjective(s.getObjective());
        List<Long> ids = readTagIds(s.getTagIds());
        vo.setTagIds(ids);
        List<String> nm = new ArrayList<>();
        for (Long id : ids) {
            String n = names.get(id);
            if (n != null) {
                nm.add(n);
            }
        }
        vo.setTagNames(nm);
        vo.setDifficultyMin(s.getDifficultyMin());
        vo.setDifficultyMax(s.getDifficultyMax());
        vo.setLessonCount(s.getLessonCount());
        vo.setProblemsPerLesson(s.getProblemsPerLesson());
        vo.setPassRule(s.getPassRule());
        return vo;
    }

    private List<Long> collectTagIds(List<TeachPlanStage> stages) {
        List<Long> out = new ArrayList<>();
        for (TeachPlanStage s : stages) {
            for (Long id : readTagIds(s.getTagIds())) {
                if (!out.contains(id)) {
                    out.add(id);
                }
            }
        }
        return out;
    }

    private Map<Long, String> tagNameMap(List<Long> ids) {
        Map<Long, String> out = new LinkedHashMap<>();
        if (ids == null || ids.isEmpty()) {
            return out;
        }
        for (Tag t : tagMapper.selectBatchIds(ids)) {
            out.put(t.getId(), t.getName());
        }
        return out;
    }

    /** 标签名 → id 索引（小写名匹配）。 */
    private Map<String, Long> tagNameIndex() {
        Map<String, Long> out = new HashMap<>();
        List<Tag> tags = tagMapper.selectList(new LambdaQueryWrapper<Tag>()
                .eq(Tag::getDeleted, false));
        for (Tag t : tags) {
            if (t.getName() != null) {
                out.putIfAbsent(t.getName().trim().toLowerCase(Locale.ROOT), t.getId());
            }
        }
        return out;
    }

    /** 标签别名 → id 索引（小写匹配）；规范名优先，别名仅作回退。 */
    private Map<String, Long> tagAliasIndex() {
        Map<String, Long> out = new HashMap<>();
        for (TagAliasRow r : tagMapper.allAliases()) {
            if (r.getAlias() != null && r.getTagId() != null) {
                out.putIfAbsent(r.getAlias().trim().toLowerCase(Locale.ROOT), r.getTagId());
            }
        }
        return out;
    }

    private List<TeachPlanStage> stagesOf(Long planId) {
        List<TeachPlanStage> list = stageMapper.selectList(new LambdaQueryWrapper<TeachPlanStage>()
                .eq(TeachPlanStage::getPlanId, planId)
                .orderByAsc(TeachPlanStage::getSeq)
                .orderByAsc(TeachPlanStage::getId));
        return list == null ? new ArrayList<>() : list;
    }

    private TeachPlan requirePlan(Long id) {
        TeachPlan p = id == null ? null : planMapper.selectById(id);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new ResourceNotFoundException("教学计划不存在: id=" + id);
        }
        return p;
    }

    private Clazz requireClazz(Long id) {
        Clazz c = id == null ? null : clazzMapper.selectById(id);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            throw new ResourceNotFoundException("班级不存在: id=" + id);
        }
        return c;
    }

    private Clazz requireVisibleClazz(Long id, CurrentUser cu) {
        Clazz c = requireClazz(id);
        if (isFullAccess(cu) || (c.getOwnerId() != null && c.getOwnerId().equals(cu.id()))
                || PermissionService.has(cu, PermKeys.CLAZZ_VIEW_STAFF)) {
            return c;
        }
        // 班内成员可见（走 clazz_member）
        if (isClazzMember(id, cu.id())) {
            return c;
        }
        throw new AccessDeniedException("无权查看该班级的教学计划");
    }

    private boolean isClazzMember(Long clazzId, Long userId) {
        if (userId == null) {
            return false;
        }
        Long cnt = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId)
                .eq(ClazzMember::getUserId, userId));
        return cnt != null && cnt > 0;
    }

    private boolean canEdit(TeachPlan p, CurrentUser cu) {
        if (isFullAccess(cu)) {
            return true;
        }
        if (SCOPE_SITE.equals(p.getScope())) {
            return PermissionService.has(cu, PermKeys.TRAIN_MANAGE);
        }
        return p.getOwnerId() != null && p.getOwnerId().equals(cu.id());
    }

    private void requireEditable(TeachPlan p, CurrentUser cu) {
        if (!canEdit(p, cu)) {
            throw new AccessDeniedException("只能编辑自己创建的教学计划（站点共享计划需 train.manage）");
        }
    }

    private void requireVisible(TeachPlan p, CurrentUser cu) {
        if (canEdit(p, cu)) {
            return;
        }
        if (SCOPE_SITE.equals(p.getScope()) && PermissionService.has(cu, PermKeys.TRAIN_MANAGE)) {
            return;
        }
        throw new AccessDeniedException("无权查看该教学计划");
    }

    private void assertCanWriteClazz(Clazz clazz, CurrentUser cu) {
        if (isFullAccess(cu) || PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY)) {
            return;
        }
        if (clazz.getOwnerId() != null && clazz.getOwnerId().equals(cu.id())
                && PermissionService.has(cu, PermKeys.CLAZZ_EDIT_OWN)) {
            return;
        }
        throw new AccessDeniedException("仅班级创建者或管理员可挂载教学计划");
    }

    private boolean isFullAccess(CurrentUser cu) {
        return roleService.isOwner(cu.id()) || RolePermissions.isAdmin(cu.permissions());
    }

    private String username(Long userId) {
        if (userId == null) {
            return null;
        }
        User u = userMapper.selectById(userId);
        return u == null ? null : u.getUsername();
    }

    private String normalizeScope(String scope) {
        if (scope == null || scope.isBlank()) {
            return SCOPE_SITE;
        }
        String s = scope.trim().toLowerCase(Locale.ROOT);
        if (!SCOPE_SITE.equals(s) && !SCOPE_TEACHER.equals(s)) {
            throw new IllegalArgumentException("scope 只能是 site 或 teacher");
        }
        return s;
    }

    private static Integer normDifficulty(Integer v) {
        if (v == null) {
            return null;
        }
        if (v < 1) {
            return 1;
        }
        return Math.min(v, 10);
    }

    private static void checkDifficulty(Integer v, String label, List<String> errs) {
        if (v != null && (v < 1 || v > 10)) {
            errs.add(label + "需在 1-10 之间");
        }
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String blankTo(String s, String def) {
        return s == null || s.isBlank() ? def : s;
    }

    private static Integer parseInt(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        if (t.isEmpty()) {
            return null;
        }
        // 容忍 "3题" / "3.0" 之类
        try {
            return (int) Math.round(Double.parseDouble(t.replaceAll("[^0-9.\\-]", "")));
        } catch (Exception e) {
            try {
                return Integer.parseInt(t.replaceAll("[^0-9\\-]", ""));
            } catch (Exception e2) {
                return null;
            }
        }
    }

    /** 拆分知识点列（逗号/顿号/分号/斜杠/竖线/空格）。 */
    private static List<String> splitTags(String s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isBlank()) {
            return out;
        }
        for (String part : s.split("[,，、;；/|\\s]+")) {
            String t = part.trim();
            if (!t.isEmpty() && !out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private String writeTagIds(List<Long> tagIds) {
        try {
            return objectMapper.writeValueAsString(tagIds == null ? List.of() : tagIds);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<Long> readTagIds(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Long> list = objectMapper.readValue(json, new TypeReference<List<Long>>() {
            });
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}
