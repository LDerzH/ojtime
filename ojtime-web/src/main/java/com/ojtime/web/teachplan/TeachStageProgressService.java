package com.ojtime.web.teachplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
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
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.teachplan.dto.ClazzTeachPlanProgressVO;
import com.ojtime.web.teachplan.dto.StageAdvanceRequest;
import com.ojtime.web.teachplan.dto.StageAdvanceResultVO;
import com.ojtime.web.teachplan.dto.StageMissingProblemVO;
import com.ojtime.web.teachplan.dto.StagePassSummaryVO;
import com.ojtime.web.teachplan.dto.StageProgressStudentVO;
import com.ojtime.web.teachplan.dto.StageProgressVO;
import com.ojtime.web.teachplan.entity.ClazzTeachPlan;
import com.ojtime.web.teachplan.entity.TeachPlan;
import com.ojtime.web.teachplan.entity.TeachPlanStage;
import com.ojtime.web.teachplan.entity.TeachStageProgress;
import com.ojtime.web.teachplan.mapper.ClazzTeachPlanMapper;
import com.ojtime.web.teachplan.mapper.TeachPlanMapper;
import com.ojtime.web.teachplan.mapper.TeachPlanStageMapper;
import com.ojtime.web.teachplan.mapper.TeachStageProgressMapper;
import com.ojtime.web.train.TrainOverrideService;
import com.ojtime.web.train.TrainPlanService;
import com.ojtime.web.train.TrainProgressService;
import com.ojtime.web.train.TrainSelectionService;
import com.ojtime.web.train.dto.TrainPlanCreateRequest;
import com.ojtime.web.train.dto.TrainPlanDetailVO;
import com.ojtime.web.train.entity.TrainExam;
import com.ojtime.web.train.entity.TrainNode;
import com.ojtime.web.train.entity.TrainNodeProblem;
import com.ojtime.web.train.entity.TrainPlan;
import com.ojtime.web.train.mapper.TrainExamMapper;
import com.ojtime.web.train.mapper.TrainPlanMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 阶段达标判定 + 老师确认推进 + 生成下一阶段训练（156 Slice2）。
 *
 * <p>判定口径（{@code teach_plan_stage.pass_rule}）：
 * <ul>
 *   <li>{@code ac_ratio}（默认）：该阶段对应训练里「必做题」的 AC 比例 ≥ threshold；</li>
 *   <li>{@code all_ac}：必做题全部 AC；</li>
 *   <li>{@code exam_pass}：复用 {@code train_exam}，按阶段考试得分比例达标；</li>
 *   <li>{@code manual}：纯人工（老师确认）。</li>
 * </ul>
 * 对<b>全班学生</b>逐人判定，达标人数 ≥ {@code minStudents}（默认 1）即提示可推进；
 * 但推进始终由老师点击确认。</p>
 *
 * <p>进度计算<b>复用</b> {@link TrainProgressService}（{@code build}）与
 * {@link TrainOverrideService}（班级基础 ⊕ 个人覆盖），不重造。</p>
 */
@Service
public class TeachStageProgressService {

    private static final Logger log = LoggerFactory.getLogger(TeachStageProgressService.class);

    private static final double DEFAULT_THRESHOLD = 0.8;
    private static final int DEFAULT_MIN_STUDENTS = 1;
    /** 明显掉队判定系数：通过率 < 达标阈值 × 0.5 视为明显掉队（157 Slice3）。 */
    private static final double LAG_FACTOR = 0.5;
    private static final String TYPE_AC_RATIO = "ac_ratio";
    private static final String TYPE_ALL_AC = "all_ac";
    private static final String TYPE_EXAM_PASS = "exam_pass";
    private static final String TYPE_MANUAL = "manual";

    private final ClazzTeachPlanMapper clazzPlanMapper;
    private final TeachPlanStageMapper stageMapper;
    private final TeachStageProgressMapper progressMapper;
    private final TeachPlanMapper teachPlanMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final UserMapper userMapper;
    private final RoleService roleService;
    private final TrainPlanMapper trainPlanMapper;
    private final TrainExamMapper trainExamMapper;
    private final TrainProgressService trainProgressService;
    private final TrainOverrideService overrideService;
    private final TrainSelectionService selectionService;
    private final TrainPlanService trainPlanService;
    private final ObjectMapper objectMapper;

    public TeachStageProgressService(ClazzTeachPlanMapper clazzPlanMapper,
                                     TeachPlanStageMapper stageMapper,
                                     TeachStageProgressMapper progressMapper,
                                     TeachPlanMapper teachPlanMapper,
                                     ClazzMapper clazzMapper,
                                     ClazzMemberMapper clazzMemberMapper,
                                     UserMapper userMapper,
                                     RoleService roleService,
                                     TrainPlanMapper trainPlanMapper,
                                     TrainExamMapper trainExamMapper,
                                     TrainProgressService trainProgressService,
                                     TrainOverrideService overrideService,
                                     TrainSelectionService selectionService,
                                     TrainPlanService trainPlanService,
                                     ObjectMapper objectMapper) {
        this.clazzPlanMapper = clazzPlanMapper;
        this.stageMapper = stageMapper;
        this.progressMapper = progressMapper;
        this.teachPlanMapper = teachPlanMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.userMapper = userMapper;
        this.roleService = roleService;
        this.trainPlanMapper = trainPlanMapper;
        this.trainExamMapper = trainExamMapper;
        this.trainProgressService = trainProgressService;
        this.overrideService = overrideService;
        this.selectionService = selectionService;
        this.trainPlanService = trainPlanService;
        this.objectMapper = objectMapper;
    }

    // ==================================================================
    // 进度总览
    // ==================================================================

    public ClazzTeachPlanProgressVO clazzProgress(Long clazzId) {
        CurrentUser cu = AuthUtils.requireUser();
        Clazz clazz = requireClazz(clazzId);
        requireVisibleClazz(clazz, cu);

        ClazzTeachPlanProgressVO vo = new ClazzTeachPlanProgressVO();
        vo.setClazzId(clazz.getId());
        vo.setClazzName(clazz.getName());
        vo.setBound(false);
        vo.setStageCount(0);
        vo.setStages(new ArrayList<>());
        vo.setTotalStudents(0);

        ClazzTeachPlan bind = bindOf(clazzId);
        if (bind == null) {
            return vo;
        }
        TeachPlan plan = teachPlanMapper.selectById(bind.getTeachPlanId());
        if (plan == null || Boolean.TRUE.equals(plan.getDeleted())) {
            return vo;
        }
        vo.setBound(true);
        vo.setTeachPlanId(plan.getId());
        vo.setTeachPlanTitle(plan.getTitle());
        vo.setTeachPlanTerm(plan.getTerm());
        vo.setCurrentStageSeq(bind.getCurrentStageSeq());

        List<TeachPlanStage> stages = stagesOf(plan.getId());
        vo.setStageCount(stages.size());
        List<StudentRef> students = classStudents(clazzId);
        vo.setTotalStudents(students.size());

        Map<Integer, TeachStageProgress> progBySeq = new HashMap<>();
        for (TeachStageProgress pr : progressMapper.selectList(new LambdaQueryWrapper<TeachStageProgress>()
                .eq(TeachStageProgress::getClazzId, clazzId)
                .eq(TeachStageProgress::getTeachPlanId, plan.getId()))) {
            progBySeq.put(pr.getStageSeq(), pr);
        }

        for (TeachPlanStage s : stages) {
            TeachStageProgress pr = progBySeq.get(s.getSeq());
            StageProgressVO sv = new StageProgressVO();
            sv.setSeq(s.getSeq());
            sv.setTitle(s.getTitle());
            sv.setObjective(s.getObjective());
            sv.setPassRule(s.getPassRule());
            sv.setCurrent(bind.getCurrentStageSeq() != null && bind.getCurrentStageSeq().equals(s.getSeq()));
            String status = pr == null || pr.getStatus() == null ? "pending" : pr.getStatus();
            sv.setStatus(status);
            Long trainPlanId = pr == null ? null : pr.getTrainPlanId();
            sv.setTrainPlanId(trainPlanId);
            if (trainPlanId != null) {
                TrainPlan tp = trainPlanMapper.selectById(trainPlanId);
                if (tp != null && !Boolean.TRUE.equals(tp.getDeleted())) {
                    sv.setTrainPlanTitle(tp.getTitle());
                }
            }
            JudgeResult jr = judge(plan, s, trainPlanId, students);
            sv.setSummary(jr.summary);
            sv.setStudents(jr.students);
            vo.getStages().add(sv);
        }
        return vo;
    }

    // ==================================================================
    // 推进 / 生成下一阶段
    // ==================================================================

    @Audit(action = "clazz.teach.plan.advance", targetType = "clazz", idArg = 0)
    @Transactional
    public StageAdvanceResultVO advance(Long clazzId, Integer seq, StageAdvanceRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可推进阶段");
        Clazz clazz = requireClazz(clazzId);
        assertCanWriteClazz(clazz, cu);
        if (seq == null || seq < 1) {
            throw new IllegalArgumentException("阶段序号不合法");
        }

        ClazzTeachPlan bind = bindOf(clazzId);
        if (bind == null) {
            throw new IllegalArgumentException("该班级未挂载教学计划");
        }
        TeachPlan plan = requireTeachPlan(bind.getTeachPlanId());
        List<TeachPlanStage> stages = stagesOf(plan.getId());
        TeachPlanStage stage = findStage(stages, seq);
        if (stage == null) {
            throw new IllegalArgumentException("阶段不存在: seq=" + seq);
        }
        int lastSeq = stages.isEmpty() ? 0 : stages.get(stages.size() - 1).getSeq();
        if (seq >= lastSeq) {
            throw new IllegalArgumentException("已是最后阶段，无法继续推进");
        }
        Integer current = bind.getCurrentStageSeq();
        if (current == null || !current.equals(seq)) {
            throw new IllegalArgumentException("只能推进当前阶段（当前为第 "
                    + (current == null ? 1 : current) + " 阶段）");
        }
        TeachStageProgress prog = progressRow(clazzId, plan.getId(), seq);
        if (prog == null || prog.getTrainPlanId() == null || "pending".equals(prog.getStatus())) {
            throw new IllegalArgumentException("该阶段尚未生成训练，无法推进，请先生成训练");
        }
        if ("passed".equals(prog.getStatus())) {
            throw new IllegalArgumentException("该阶段已通过，请勿重复推进");
        }

        OffsetDateTime now = OffsetDateTime.now();
        prog.setStatus("passed");
        prog.setPassedAt(now);
        prog.setConfirmedBy(cu.id());
        prog.setUpdatedAt(now);
        progressMapper.updateById(prog);

        bind.setCurrentStageSeq(seq + 1);
        bind.setUpdatedAt(now);
        clazzPlanMapper.updateById(bind);

        StageAdvanceResultVO vo = new StageAdvanceResultVO();
        vo.setClazzId(clazzId);
        vo.setAdvancedSeq(seq);
        vo.setCurrentStageSeq(bind.getCurrentStageSeq());
        vo.setPassedAt(now);
        vo.setNextGenerated(false);
        vo.setMessage("已推进到第 " + bind.getCurrentStageSeq() + " 阶段");

        if (req != null && Boolean.TRUE.equals(req.getGenerateNext())) {
            TeachPlanStage next = findStage(stages, seq + 1);
            if (next != null) {
                try {
                    TrainPlanDetailVO detail = doGenerate(clazz, next, req);
                    vo.setNextTrainPlanId(detail.getId());
                    vo.setNextTrainPlanTitle(detail.getTitle());
                    vo.setNextGenerated(true);
                    vo.setMessage("已推进到第 " + bind.getCurrentStageSeq()
                            + " 阶段，并生成下一阶段训练：" + detail.getTitle());
                } catch (Exception e) {
                    log.warn("推进后生成下一阶段训练失败: {}", e.getMessage());
                    vo.setMessage("已推进到第 " + bind.getCurrentStageSeq()
                            + " 阶段，但生成下一阶段训练失败：" + safe(e.getMessage()));
                }
            }
        }
        return vo;
    }

    @Audit(action = "clazz.teach.plan.generate-next", targetType = "clazz", idArg = 0)
    @Transactional
    public StageAdvanceResultVO generateNext(Long clazzId, Integer seq, StageAdvanceRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可生成训练");
        Clazz clazz = requireClazz(clazzId);
        assertCanWriteClazz(clazz, cu);
        if (seq == null || seq < 0) {
            throw new IllegalArgumentException("阶段序号不合法");
        }
        ClazzTeachPlan bind = bindOf(clazzId);
        if (bind == null) {
            throw new IllegalArgumentException("该班级未挂载教学计划");
        }
        TeachPlan plan = requireTeachPlan(bind.getTeachPlanId());
        List<TeachPlanStage> stages = stagesOf(plan.getId());
        // generate-next(seq) = 生成第 seq+1 阶段训练（seq=0 → 第 1 阶段）
        TeachPlanStage target = findStage(stages, seq + 1);
        if (target == null) {
            throw new IllegalArgumentException(seq + 1 > (stages.isEmpty() ? 0 : stages.get(stages.size() - 1).getSeq())
                    ? "已是最后阶段，没有下一阶段可生成" : "目标阶段不存在: seq=" + (seq + 1));
        }
        TrainPlanDetailVO detail = doGenerate(clazz, target, req);
        StageAdvanceResultVO vo = new StageAdvanceResultVO();
        vo.setClazzId(clazzId);
        vo.setGeneratedStageSeq(target.getSeq());
        vo.setNextTrainPlanId(detail.getId());
        vo.setNextTrainPlanTitle(detail.getTitle());
        vo.setNextGenerated(true);
        vo.setMessage("已生成第 " + target.getSeq() + " 阶段训练：" + detail.getTitle());
        return vo;
    }

    /** 复用 Slice1 建训练链路（scope=class + stageId），不新增生成逻辑。 */
    private TrainPlanDetailVO doGenerate(Clazz clazz, TeachPlanStage stage, StageAdvanceRequest req) {
        TrainPlanCreateRequest r = new TrainPlanCreateRequest();
        r.setScope("class");
        r.setClazzId(clazz.getId());
        r.setStageId(stage.getId());
        boolean hasTitle = req != null && req.getTitle() != null && !req.getTitle().isBlank();
        r.setTitle(hasTitle ? req.getTitle().trim()
                : "第 " + stage.getSeq() + " 阶段 · " + stage.getTitle());
        if (req != null) {
            r.setMode(req.getMode());
            r.setLessonCount(req.getLessonCount());
            r.setProblemsPerLesson(req.getProblemsPerLesson());
        }
        TrainPlanDetailVO detail = trainPlanService.create(r);
        if (detail == null || detail.getId() == null) {
            throw new IllegalStateException("生成训练失败（可能 AI 调用失败），可改用规则模式（mode=rule）重试");
        }
        return detail;
    }

    // ==================================================================
    // 达标判定
    // ==================================================================

    private JudgeResult judge(TeachPlan plan, TeachPlanStage stage, Long trainPlanId, List<StudentRef> students) {
        JudgeResult jr = new JudgeResult();
        PassRule rule = parseRule(stage.getPassRule());
        StagePassSummaryVO s = new StagePassSummaryVO();
        jr.summary = s;
        jr.students = new ArrayList<>();
        s.setType(rule.type);
        s.setThreshold(rule.threshold);
        s.setMinStudents(rule.minStudents);
        s.setTotalStudents(students.size());
        s.setPassedCount(0);
        s.setCanAdvance(false);
        s.setJudged(false);

        if (trainPlanId == null) {
            s.setMessage("该阶段尚未生成训练");
            return jr;
        }
        TrainPlan tp = trainPlanMapper.selectById(trainPlanId);
        if (tp == null || Boolean.TRUE.equals(tp.getDeleted())) {
            s.setMessage("该阶段对应训练已删除，无法判定");
            return jr;
        }
        if (TYPE_MANUAL.equals(rule.type)) {
            s.setJudged(false);
            s.setCanAdvance(true);
            s.setNotPassedCount(0);
            s.setLaggingCount(0);
            s.setLagThreshold(round4(rule.threshold * LAG_FACTOR));
            s.setMessage("人工判定：由老师确认是否推进");
            return jr;
        }
        if (TYPE_EXAM_PASS.equals(rule.type)) {
            return judgeExam(tp, students, rule, s, jr);
        }

        // ac_ratio / all_ac：复用 TrainProgressService 的节点完成判定
        double base = TYPE_ALL_AC.equals(rule.type) ? 1.0 : rule.threshold;
        double lagThreshold = base * LAG_FACTOR;
        int passed = 0;
        int notPassed = 0;
        int lagging = 0;
        for (StudentRef st : students) {
            StageProgressStudentVO sv = calcStudent(tp, st, rule);
            double r = sv.getRatio() == null ? 0.0 : sv.getRatio();
            boolean lag = !Boolean.TRUE.equals(sv.getPassed()) && r + 1e-9 < lagThreshold;
            sv.setLagging(lag);
            if (lag) {
                lagging++;
            }
            jr.students.add(sv);
            if (Boolean.TRUE.equals(sv.getPassed())) {
                passed++;
            } else {
                notPassed++;
            }
        }
        s.setPassedCount(passed);
        s.setNotPassedCount(notPassed);
        s.setLaggingCount(lagging);
        s.setLagThreshold(round4(lagThreshold));
        s.setJudged(true);
        s.setCanAdvance(passed >= rule.minStudents);
        String kind = TYPE_ALL_AC.equals(rule.type) ? "必做题全部 AC" : "必做题 AC 比例 ≥ " + pct(rule.threshold);
        s.setMessage(passed + "/" + students.size() + " 人达标（口径：" + kind
                + "；需 ≥ " + rule.minStudents + " 人）");
        return jr;
    }

    /** 单个学生的必做题 AC 统计（复用 merge + build）。 */
    private StageProgressStudentVO calcStudent(TrainPlan tp, StudentRef st, PassRule rule) {
        StageProgressStudentVO sv = new StageProgressStudentVO();
        sv.setUserId(st.id);
        sv.setUsername(st.username);
        TrainOverrideService.MergedPlan merged = overrideService.merge(tp, st.id);
        Set<Long> acIds = trainProgressService.acProblemIds(st.id);
        TrainProgressService.Progress prog = trainProgressService.build(merged.nodes, merged.problems, acIds);

        int total = 0;
        int solved = 0;
        for (TrainProgressService.NodeState ns : prog.nodes.values()) {
            if ("skipped".equals(ns.status)) {
                continue;
            }
            total += ns.requiredCount;
            solved += ns.solvedRequired;
        }
        double ratio = total == 0 ? 0.0 : (double) solved / total;
        boolean passed;
        if (TYPE_ALL_AC.equals(rule.type)) {
            passed = total > 0 && solved == total;
        } else {
            passed = total > 0 && ratio + 1e-9 >= rule.threshold;
        }
        sv.setRequiredCount(total);
        sv.setSolvedCount(solved);
        sv.setRatio(round4(ratio));
        sv.setPassed(passed);

        // 未过的必做题（与 build 的「必做题」口径保持一致）
        List<StageMissingProblemVO> missing = new ArrayList<>();
        for (Map.Entry<Long, List<TrainNodeProblem>> e : merged.problems.entrySet()) {
            TrainProgressService.NodeState ns = prog.nodes.get(e.getKey());
            if (ns != null && "skipped".equals(ns.status)) {
                continue;
            }
            List<TrainNodeProblem> list = e.getValue();
            boolean anyRequired = false;
            for (TrainNodeProblem np : list) {
                if (isRequired(np)) {
                    anyRequired = true;
                    break;
                }
            }
            for (TrainNodeProblem np : list) {
                boolean req = anyRequired ? isRequired(np) : true;
                if (!req || acIds.contains(np.getProblemId())) {
                    continue;
                }
                StageMissingProblemVO m = new StageMissingProblemVO();
                m.setProblemId(np.getProblemId());
                Problem p = selectionService.getProblem(np.getProblemId());
                if (p != null) {
                    m.setPid(p.getPid());
                    m.setTitle(p.getTitle());
                }
                missing.add(m);
            }
        }
        sv.setMissing(missing);
        return sv;
    }

    private JudgeResult judgeExam(TrainPlan tp, List<StudentRef> students, PassRule rule,
                                  StagePassSummaryVO s, JudgeResult jr) {
        List<TrainExam> exams = trainExamMapper.selectList(new LambdaQueryWrapper<TrainExam>()
                .eq(TrainExam::getPlanId, tp.getId())
                .orderByDesc(TrainExam::getId));
        if (exams.isEmpty() && tp.getClazzId() != null) {
            exams = trainExamMapper.selectList(new LambdaQueryWrapper<TrainExam>()
                    .eq(TrainExam::getClazzId, tp.getClazzId())
                    .eq(TrainExam::getScope, "class")
                    .orderByDesc(TrainExam::getId));
        }
        if (exams.isEmpty()) {
            s.setMessage("该阶段未关联阶段考试（未找到 train_exam），无法自动判定；请先创建阶段考试或改用人工判定");
            return jr;
        }
        TrainExam exam = null;
        for (TrainExam e : exams) {
            if ("reviewed".equals(e.getStatus())) {
                exam = e;
                break;
            }
        }
        if (exam == null) {
            exam = exams.get(0);
        }
        if (!"reviewed".equals(exam.getStatus()) || exam.getReview() == null || exam.getReview().isBlank()) {
            s.setMessage("阶段考试「" + safe(exam.getTitle()) + "」尚未复盘，无法自动判定");
            return jr;
        }
        int full = exam.getTotalScore() == null || exam.getTotalScore() <= 0 ? 0 : exam.getTotalScore();
        Map<Long, Integer> scoreByUser = new HashMap<>();
        try {
            JsonNode root = objectMapper.readTree(exam.getReview());
            JsonNode rows = root.get("rows");
            if (rows != null && rows.isArray()) {
                for (JsonNode r : rows) {
                    if (r.hasNonNull("userId")) {
                        long uid = r.get("userId").asLong();
                        int sc = r.hasNonNull("totalScore") ? r.get("totalScore").asInt() : 0;
                        scoreByUser.put(uid, Math.max(scoreByUser.getOrDefault(uid, 0), sc));
                    }
                }
            }
        } catch (Exception e) {
            s.setMessage("阶段考试复盘数据解析失败，无法自动判定");
            return jr;
        }
        if (scoreByUser.isEmpty()) {
            s.setMessage("阶段考试复盘无逐人得分数据，无法自动判定");
            return jr;
        }
        int passed = 0;
        int notPassed = 0;
        int lagging = 0;
        double lagThreshold = rule.threshold * LAG_FACTOR;
        for (StudentRef st : students) {
            int sc = scoreByUser.getOrDefault(st.id, 0);
            double ratio = full == 0 ? 0.0 : (double) sc / full;
            boolean ok = full > 0 && ratio + 1e-9 >= rule.threshold;
            StageProgressStudentVO sv = new StageProgressStudentVO();
            sv.setUserId(st.id);
            sv.setUsername(st.username);
            sv.setRequiredCount(full);
            sv.setSolvedCount(sc);
            sv.setRatio(round4(ratio));
            sv.setPassed(ok);
            boolean lag = !ok && ratio + 1e-9 < lagThreshold;
            sv.setLagging(lag);
            if (lag) {
                lagging++;
            }
            jr.students.add(sv);
            if (ok) {
                passed++;
            } else {
                notPassed++;
            }
        }
        s.setPassedCount(passed);
        s.setNotPassedCount(notPassed);
        s.setLaggingCount(lagging);
        s.setLagThreshold(round4(lagThreshold));
        s.setJudged(true);
        s.setCanAdvance(passed >= rule.minStudents);
        s.setMessage("阶段考试「" + safe(exam.getTitle()) + "」：" + passed + "/" + students.size()
                + " 人达标（得分比例 ≥ " + pct(rule.threshold) + "）");
        return jr;
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private ClazzTeachPlan bindOf(Long clazzId) {
        return clazzPlanMapper.selectOne(new LambdaQueryWrapper<ClazzTeachPlan>()
                .eq(ClazzTeachPlan::getClazzId, clazzId));
    }

    private TeachStageProgress progressRow(Long clazzId, Long teachPlanId, Integer seq) {
        return progressMapper.selectOne(new LambdaQueryWrapper<TeachStageProgress>()
                .eq(TeachStageProgress::getClazzId, clazzId)
                .eq(TeachStageProgress::getTeachPlanId, teachPlanId)
                .eq(TeachStageProgress::getStageSeq, seq));
    }

    private List<TeachPlanStage> stagesOf(Long planId) {
        List<TeachPlanStage> list = stageMapper.selectList(new LambdaQueryWrapper<TeachPlanStage>()
                .eq(TeachPlanStage::getPlanId, planId)
                .orderByAsc(TeachPlanStage::getSeq)
                .orderByAsc(TeachPlanStage::getId));
        return list == null ? new ArrayList<>() : list;
    }

    private TeachPlanStage findStage(List<TeachPlanStage> stages, int seq) {
        for (TeachPlanStage s : stages) {
            if (s.getSeq() != null && s.getSeq() == seq) {
                return s;
            }
        }
        return null;
    }

    private List<StudentRef> classStudents(Long clazzId) {
        List<StudentRef> out = new ArrayList<>();
        List<ClazzMember> members = clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId)
                .orderByAsc(ClazzMember::getJoinedAt));
        Set<Long> staff = roleService.staffUserIds();
        for (ClazzMember m : members) {
            if (m.getUserId() == null || (staff != null && staff.contains(m.getUserId()))) {
                continue;
            }
            User u = userMapper.selectById(m.getUserId());
            if (u == null) {
                continue;
            }
            out.add(new StudentRef(u.getId(), u.getUsername()));
        }
        return out;
    }

    private PassRule parseRule(String json) {
        PassRule r = new PassRule();
        r.type = TYPE_AC_RATIO;
        r.threshold = DEFAULT_THRESHOLD;
        r.minStudents = DEFAULT_MIN_STUDENTS;
        if (json != null && !json.isBlank()) {
            try {
                JsonNode n = objectMapper.readTree(json);
                if (n.hasNonNull("type")) {
                    r.type = normalizeType(n.get("type").asText());
                }
                if (n.hasNonNull("threshold")) {
                    r.threshold = n.get("threshold").asDouble();
                }
                if (n.hasNonNull("minStudents")) {
                    r.minStudents = n.get("minStudents").asInt();
                }
            } catch (Exception e) {
                log.debug("pass_rule 解析失败，用默认口径: {}", e.getMessage());
            }
        }
        if (r.threshold < 0) {
            r.threshold = 0;
        }
        if (r.threshold > 1) {
            r.threshold = 1;
        }
        if (r.minStudents < 1) {
            r.minStudents = 1;
        }
        return r;
    }

    private static String normalizeType(String t) {
        String s = t == null ? "" : t.trim().toLowerCase(Locale.ROOT);
        return switch (s) {
            case TYPE_ALL_AC, TYPE_EXAM_PASS, TYPE_MANUAL, TYPE_AC_RATIO -> s;
            default -> TYPE_AC_RATIO;
        };
    }

    private static boolean isRequired(TrainNodeProblem np) {
        return np.getRequired() == null || Boolean.TRUE.equals(np.getRequired());
    }

    private static double round4(double v) {
        return Math.round(v * 10000d) / 10000d;
    }

    private static String pct(double v) {
        return Math.round(v * 100) + "%";
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private TeachPlan requireTeachPlan(Long id) {
        TeachPlan p = id == null ? null : teachPlanMapper.selectById(id);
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

    private void requireVisibleClazz(Clazz c, CurrentUser cu) {
        if (isFullAccess(cu) || (c.getOwnerId() != null && c.getOwnerId().equals(cu.id()))
                || PermissionService.has(cu, PermKeys.CLAZZ_VIEW_STAFF)) {
            return;
        }
        Long cnt = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, c.getId())
                .eq(ClazzMember::getUserId, cu.id()));
        if (cnt != null && cnt > 0) {
            return;
        }
        throw new AccessDeniedException("无权查看该班级的教学计划进度");
    }

    private void assertCanWriteClazz(Clazz clazz, CurrentUser cu) {
        if (isFullAccess(cu) || PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY)) {
            return;
        }
        if (clazz.getOwnerId() != null && clazz.getOwnerId().equals(cu.id())
                && PermissionService.has(cu, PermKeys.CLAZZ_EDIT_OWN)) {
            return;
        }
        throw new AccessDeniedException("仅班级创建者或管理员可推进教学计划");
    }

    private boolean isFullAccess(CurrentUser cu) {
        return roleService.isOwner(cu.id()) || RolePermissions.isAdmin(cu.permissions());
    }

    // ---- 内部类型 ----

    private static class StudentRef {
        final Long id;
        final String username;

        StudentRef(Long id, String username) {
            this.id = id;
            this.username = username;
        }
    }

    private static class PassRule {
        String type;
        double threshold;
        int minStudents;
    }

    private static class JudgeResult {
        StagePassSummaryVO summary;
        List<StageProgressStudentVO> students;
    }
}
