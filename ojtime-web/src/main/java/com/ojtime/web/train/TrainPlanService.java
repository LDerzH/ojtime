package com.ojtime.web.train;

import com.ojtime.web.ai.teacher.TeacherAiConfigService;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.train.dto.TrainDirectionDTO;
import com.ojtime.web.train.dto.TrainIntentAnalysisVO;
import com.ojtime.web.train.dto.TrainNodeProblemVO;
import com.ojtime.web.train.dto.TrainNodeVO;
import com.ojtime.web.train.dto.TrainPlanCreateRequest;
import com.ojtime.web.train.dto.TrainPlanDetailVO;
import com.ojtime.web.train.dto.TrainPlanVersionVO;
import com.ojtime.web.train.dto.TrainStudentSummaryVO;
import com.ojtime.web.train.entity.TrainDirection;
import com.ojtime.web.train.entity.TrainNode;
import com.ojtime.web.train.entity.TrainNodeProblem;
import com.ojtime.web.train.entity.TrainPlan;
import com.ojtime.web.train.entity.TrainPlanVersion;
import com.ojtime.web.train.entity.TrainPlanStudent;
import com.ojtime.web.train.mapper.TrainDirectionMapper;
import com.ojtime.web.train.mapper.TrainNodeMapper;
import com.ojtime.web.train.mapper.TrainNodeProblemMapper;
import com.ojtime.web.train.mapper.TrainPlanMapper;
import com.ojtime.web.train.mapper.TrainPlanVersionMapper;
import com.ojtime.web.train.mapper.TrainPlanStudentMapper;
import com.ojtime.web.teachplan.entity.ClazzTeachPlan;
import com.ojtime.web.teachplan.entity.TeachPlanStage;
import com.ojtime.web.teachplan.entity.TeachStageProgress;
import com.ojtime.web.teachplan.mapper.ClazzTeachPlanMapper;
import com.ojtime.web.teachplan.mapper.TeachPlanStageMapper;
import com.ojtime.web.teachplan.mapper.TeachStageProgressMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 供教学计划推进阶段时创建训练草稿。 */
@Service
public class TrainPlanService {

    private static final Logger log = LoggerFactory.getLogger(TrainPlanService.class);

    private static final int DEFAULT_LESSONS = 3;
    private static final int DEFAULT_PER_LESSON = 3;
    private static final int MAX_LESSONS = 30;
    private static final int MAX_PER_LESSON = 20;

    private final TrainPlanMapper planMapper;
    private final TrainNodeMapper nodeMapper;
    private final TrainNodeProblemMapper nodeProblemMapper;
    private final TrainDirectionMapper directionMapper;
    private final TrainPlanVersionMapper versionMapper;
    private final TrainPlanStudentMapper planStudentMapper;
    private final TrainSelectionService selectionService;
    private final TrainAiSelectionService aiSelectionService;
    private final TeacherAiConfigService teacherAiConfigService;
    private final ClazzMapper clazzMapper;
    private final ClazzService clazzService;
    private final UserMapper userMapper;
    private final TrainOverrideService overrideService;
    private final TrainAiIntentService aiIntentService;
    private final ObjectMapper objectMapper;
    /** 155：教学阶段 / 班级挂载 / 阶段进度（按教学计划建训练用）。 */
    private final TeachPlanStageMapper teachStageMapper;
    private final ClazzTeachPlanMapper clazzTeachPlanMapper;
    private final TeachStageProgressMapper teachStageProgressMapper;
    /** 教学班上课时间 → 自动排课次日期。 */
    private final TrainScheduleService scheduleService;

    public TrainPlanService(TrainPlanMapper planMapper,
                            TrainNodeMapper nodeMapper,
                            TrainNodeProblemMapper nodeProblemMapper,
                            TrainDirectionMapper directionMapper,
                            TrainPlanVersionMapper versionMapper,
                            TrainPlanStudentMapper planStudentMapper,
                            TrainSelectionService selectionService,
                            TrainAiSelectionService aiSelectionService,
                            TeacherAiConfigService teacherAiConfigService,
                            ClazzMapper clazzMapper,
                            ClazzService clazzService,
                            UserMapper userMapper,
                            TrainOverrideService overrideService,
                            TrainAiIntentService aiIntentService,
                            ObjectMapper objectMapper,
                            TeachPlanStageMapper teachStageMapper,
                            ClazzTeachPlanMapper clazzTeachPlanMapper,
                            TeachStageProgressMapper teachStageProgressMapper,
                            TrainScheduleService scheduleService) {
        this.planMapper = planMapper;
        this.nodeMapper = nodeMapper;
        this.nodeProblemMapper = nodeProblemMapper;
        this.directionMapper = directionMapper;
        this.versionMapper = versionMapper;
        this.planStudentMapper = planStudentMapper;
        this.selectionService = selectionService;
        this.aiSelectionService = aiSelectionService;
        this.teacherAiConfigService = teacherAiConfigService;
        this.clazzMapper = clazzMapper;
        this.clazzService = clazzService;
        this.userMapper = userMapper;
        this.overrideService = overrideService;
        this.aiIntentService = aiIntentService;
        this.objectMapper = objectMapper;
        this.teachStageMapper = teachStageMapper;
        this.clazzTeachPlanMapper = clazzTeachPlanMapper;
        this.teachStageProgressMapper = teachStageProgressMapper;
        this.scheduleService = scheduleService;
    }

    // ==================================================================
    // 建草稿
    // ==================================================================

    /** 校验建计划参数并构造草稿。 */
    private Prepared prepare(TrainPlanCreateRequest req, CurrentUser cu) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String scope = normalizeScope(req.getScope());
        TrainDirectionDTO dir = req.getDirection() == null ? new TrainDirectionDTO() : req.getDirection();

        Long clazzId = req.getClazzId();
        Long studentId = null;
        if ("student".equals(scope)) {
            studentId = req.getStudentId();
            if (studentId == null) {
                throw new IllegalArgumentException("按单人建计划必须指定 studentId");
            }
            if (userMapper.selectById(studentId) == null) {
                throw new IllegalArgumentException("学生不存在: id=" + studentId);
            }
            if (clazzId != null) {
                requireClazz(clazzId);
                if (!clazzService.isMember(clazzId, studentId)) {
                    throw new IllegalArgumentException("该学生不在所选班级中");
                }
            } else {
                List<Long> myClazz = clazzService.memberClazzIds(studentId);
                if (!myClazz.isEmpty()) {
                    clazzId = myClazz.get(0);
                }
            }
        } else {
            if (clazzId == null) {
                throw new IllegalArgumentException("按班级建计划必须指定 clazzId");
            }
            requireClazz(clazzId);
        }

        TeachPlanStage stage = null;
        if (req.getStageId() != null) {
            stage = requireTeachStage(req.getStageId());
            if (!"class".equals(scope)) {
                throw new IllegalArgumentException("按教学计划建训练仅支持班级范围（scope=class）");
            }
            Long boundPlanId = boundTeachPlanId(clazzId);
            if (boundPlanId == null || !boundPlanId.equals(stage.getPlanId())) {
                throw new IllegalArgumentException("该班级未挂载该阶段所属的教学计划");
            }
            applyStageDefaults(dir, stage);
        }

        int lessons = req.getLessonCount() != null
                ? clamp(req.getLessonCount(), DEFAULT_LESSONS, MAX_LESSONS)
                : clamp(stage == null ? null : stage.getLessonCount(), DEFAULT_LESSONS, MAX_LESSONS);
        int per = req.getProblemsPerLesson() != null
                ? clamp(req.getProblemsPerLesson(), DEFAULT_PER_LESSON, MAX_PER_LESSON)
                : clamp(stage == null ? null : stage.getProblemsPerLesson(), DEFAULT_PER_LESSON, MAX_PER_LESSON);

        TrainPlan plan = new TrainPlan();
        plan.setTitle(req.getTitle() == null || req.getTitle().isBlank()
                ? defaultTitle(scope, clazzId, studentId) : req.getTitle().trim());
        plan.setOwnerTeacherId(cu.id());
        plan.setScope(scope);
        plan.setClazzId(clazzId);
        plan.setStudentId(studentId);
        plan.setStatus("draft");
        plan.setVersion(1);
        plan.setDeleted(false);
        plan.setSource(stage == null ? "free" : "teach_plan");
        plan.setTeachStageId(stage == null ? null : stage.getId());
        plan.setCreatedAt(OffsetDateTime.now());
        plan.setUpdatedAt(OffsetDateTime.now());

        Prepared p = new Prepared();
        p.plan = plan;
        p.dir = dir;
        p.stage = stage;
        p.lessons = lessons;
        p.per = per;
        p.mode = normalizeMode(req.getMode());
        return p;
    }

    @Transactional
    public TrainPlanDetailVO create(TrainPlanCreateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可创建训练计划");
        Prepared prep = prepare(req, cu);
        TrainPlan plan = prep.plan;
        TrainDirectionDTO dir = prep.dir;
        int lessons = prep.lessons;
        int per = prep.per;
        String mode = prep.mode;
        TeachPlanStage stage = prep.stage;

        GenerationResult gen = generateDrafts(cu.id(), plan, dir, lessons, per, mode);
        if (gen.aiFailed) {
            TrainPlanDetailVO fail = new TrainPlanDetailVO();
            fail.setTitle(plan.getTitle());
            fail.setScope(plan.getScope());
            fail.setClazzId(plan.getClazzId());
            fail.setClazzName(clazzName(plan.getClazzId()));
            fail.setStudentId(plan.getStudentId());
            fail.setStudentName(username(plan.getStudentId()));
            fail.setDirection(dir);
            fail.setMode("ai_failed");
            fail.setSuggestions(gen.suggestions);
            return fail;
        }

        planMapper.insert(plan);
        saveDirection(plan.getId(), gen.effectiveDirection != null ? gen.effectiveDirection : dir, gen.intentAnalysis);
        persistNodes(plan.getId(), gen.drafts, 0);

        if (stage != null) {
            upsertStageProgress(plan.getClazzId(), stage.getPlanId(), stage.getSeq(), plan.getId(), "running");
        }

        List<String> suggestions = new ArrayList<>(gen.suggestions);
        appendShortageSuggestions(suggestions, dir, plan, gen.drafts, lessons, per);

        TrainPlanDetailVO vo = toDetail(plan, suggestions);
        vo.setMode(gen.effectiveMode);
        return vo;
    }

    /** 共用预备数据。 */
    private static class Prepared {
        TrainPlan plan;
        TrainDirectionDTO dir;
        TeachPlanStage stage;
        int lessons;
        int per;
        String mode;
    }

    private static String safe(String s) {
        return s == null ? "未知错误" : s;
    }

    // ==================================================================
    // 生成（AI / 规则）
    // ==================================================================

    private GenerationResult generateDrafts(Long teacherId, TrainPlan plan, TrainDirectionDTO dir,
                                            int lessons, int per, String mode) {
        return selectDrafts(teacherId, dir, lessons, per, mode, excludeForPlan(plan));
    }

    /** 选题主体：给定排除集合（班级范围=全班任一成员 AC；单人范围=该生 AC）。 */
    private GenerationResult selectDrafts(Long teacherId, TrainDirectionDTO dir,
                                          int lessons, int per, String mode, Set<Long> exclude) {
        GenerationResult out = new GenerationResult();
        TrainDirectionDTO useDir = dir;

        // 硬校验（AI / 规则均适用）：意向与标签不能都为空——至少提供一个方向条件。
        boolean hasIntent = useDir != null && useDir.getIntent() != null && !useDir.getIntent().isBlank();
        boolean hasTags = useDir != null && useDir.getTagIds() != null && !useDir.getTagIds().isEmpty();
        if (!hasIntent && !hasTags) {
            throw new IllegalArgumentException("请至少填写训练意向或选择知识点标签");
        }

        // 规则模式：确定性选题（不做意向解析，不调 AI）
        if ("rule".equals(mode)) {
            useDir = normalizeDirection(useDir);
            List<Problem> pool = selectionService.candidates(useDir, exclude, TrainSelectionService.CANDIDATE_LIMIT);
            out.drafts = selectionService.distributeByRule(pool, lessons, per);
            out.effectiveMode = "rule";
            out.effectiveDirection = useDir;
            return out;
        }

        // AI / 自动：先解析可用 provider
        List<com.ojtime.web.ai.dto.AiProvider> providers =
                teacherAiConfigService.resolveProviders(teacherId);

        if (providers.isEmpty()) {
            if ("auto".equals(mode)) {
                useDir = normalizeDirection(useDir);
                out.suggestions.add("当前没有可用的 AI 配置（也未获站点 AI 授权），已用规则模式选题。");
                out.drafts = selectionService.distributeByRule(
                        selectionService.candidates(useDir, exclude, TrainSelectionService.CANDIDATE_LIMIT), lessons, per);
                out.effectiveMode = "rule";
                out.effectiveDirection = useDir;
                return out;
            }
            out.aiFailed = true;
            out.suggestions.add("AI 调用失败：当前没有可用的 AI 配置（也未获站点 AI 授权）。是否改用规则模式重新生成？");
            return out;
        }

        String intent = useDir == null ? null : useDir.getIntent();

        // 意向驱动（P4）：AI 先理解教师想法 → 知识点/难度/方向（标签不再作为前置）
        if (intent != null && !intent.isBlank()) {
            try {
                TrainIntentAnalysisVO analysis = aiIntentService.analyze(providers, intent);
                out.intentAnalysis = analysis;
                useDir = applyAnalysis(useDir, analysis);
            } catch (Exception e) {
                // 不自动回落：把失败态交给教师显式确认
                log.warn("AI 意向解析失败（不自动回落规则模式）: {}", e.getMessage());
                out.aiFailed = true;
                out.suggestions.add("AI 意向解析失败：" + safe(e.getMessage()) + "。是否改用规则模式重新生成？");
                return out;
            }
        }
        useDir = normalizeDirection(useDir);
        out.effectiveDirection = useDir;

        List<Problem> pool = selectionService.candidates(useDir, exclude, TrainSelectionService.CANDIDATE_LIMIT);

        // 意向解析出的知识点在题库映射不到题时，放宽为「仅按难度」再取一次池
        if (pool.isEmpty() && useDir.getTagIds() != null && !useDir.getTagIds().isEmpty()) {
            TrainDirectionDTO relaxed = normalizeDirection(copyWithoutTags(useDir));
            List<Problem> relaxedPool =
                    selectionService.candidates(relaxed, exclude, TrainSelectionService.CANDIDATE_LIMIT);
            if (!relaxedPool.isEmpty()) {
                pool = relaxedPool;
                useDir = relaxed;
                out.effectiveDirection = useDir;
                out.suggestions.add("意向中的知识点在本地题库暂无可匹配题目，已放宽为仅按难度区间选题。");
            }
        }

        if (pool.isEmpty()) {
            if ("auto".equals(mode)) {
                out.suggestions.add("题目池为空，AI 无从选起，已用规则模式（同样无题）。");
                out.drafts = selectionService.distributeByRule(pool, lessons, per);
                out.effectiveMode = "rule";
                return out;
            }
            out.aiFailed = true;
            out.suggestions.add("AI 调用失败：题目池为空，AI 无从选起。是否改用规则模式重新生成？");
            return out;
        }

        try {
            Map<Long, List<String>> tags = selectionService.tagNamesOf(
                    pool.stream().map(Problem::getId).toList());
            List<TrainSelectionService.LessonDraft> drafts = aiSelectionService.generate(
                    providers, useDir, useDir.getIntent(), pool,
                    selectionService.tagNames(useDir.getTagIds()), tags, lessons, per);
            out.drafts = drafts;
            out.effectiveMode = "ai";
            return out;
        } catch (Exception e) {
            // 不再自动回落：把失败态交给教师显式确认
            log.warn("AI 选题失败（不自动回落规则模式）: {}", e.getMessage());
            out.aiFailed = true;
            out.suggestions.add("AI 调用失败：" + safe(e.getMessage()) + "。是否改用规则模式重新生成？");
            return out;
        }
    }

    // ------------------------------------------------------------------
    // 意向驱动（P4）：方向融合 / 规范化
    // ------------------------------------------------------------------

    /** 把 AI 意向解析结果融合进方向：知识点名→标签 id 并入，难度/说明仅在教师未填时采用。 */
    private TrainDirectionDTO applyAnalysis(TrainDirectionDTO dir, TrainIntentAnalysisVO analysis) {
        TrainDirectionDTO out = copyDirection(dir);
        List<Long> mapped = selectionService.tagIdsByName(analysis.getKnowledgePoints());
        analysis.setTagIds(mapped);
        List<Long> tagIds = new ArrayList<>(out.getTagIds());
        for (Long id : mapped) {
            if (!tagIds.contains(id)) {
                tagIds.add(id);
            }
        }
        out.setTagIds(tagIds);
        if (out.getDifficultyMin() == null && analysis.getDifficultyMin() != null) {
            out.setDifficultyMin(analysis.getDifficultyMin());
        }
        if (out.getDifficultyMax() == null && analysis.getDifficultyMax() != null) {
            out.setDifficultyMax(analysis.getDifficultyMax());
        }
        if (out.getDescription() == null || out.getDescription().isBlank()) {
            out.setDescription(analysis.getSummary());
        }
        out.setAnalysis(analysis);
        return out;
    }

    private TrainDirectionDTO normalizeDirection(TrainDirectionDTO dir) {
        TrainDirectionDTO out = copyDirection(dir);
        if (out.getDifficultyMin() == null || out.getDifficultyMin() < 1) {
            out.setDifficultyMin(1);
        }
        if (out.getDifficultyMax() == null || out.getDifficultyMax() > 10) {
            out.setDifficultyMax(10);
        }
        if (out.getDifficultyMin() > out.getDifficultyMax()) {
            int t = out.getDifficultyMin();
            out.setDifficultyMin(out.getDifficultyMax());
            out.setDifficultyMax(t);
        }
        if (out.getTagIds() == null) {
            out.setTagIds(new ArrayList<>());
        }
        return out;
    }

    private TrainDirectionDTO copyDirection(TrainDirectionDTO dir) {
        TrainDirectionDTO out = new TrainDirectionDTO();
        if (dir == null) {
            out.setDifficultyMin(1);
            out.setDifficultyMax(10);
            return out;
        }
        out.setTagIds(dir.getTagIds() == null ? new ArrayList<>() : new ArrayList<>(dir.getTagIds()));
        out.setDifficultyMin(dir.getDifficultyMin());
        out.setDifficultyMax(dir.getDifficultyMax());
        out.setDescription(dir.getDescription());
        out.setIntent(dir.getIntent());
        out.setAnalysis(dir.getAnalysis());
        return out;
    }

    private TrainDirectionDTO copyWithoutTags(TrainDirectionDTO dir) {
        TrainDirectionDTO out = copyDirection(dir);
        out.setTagIds(new ArrayList<>());
        return out;
    }

    /**
     * 选题需排除的题目：
     * <ul>
     *   <li>单人范围：该生已 AC 的题；</li>
     *   <li>班级范围：<b>班内任一成员</b>已 AC 的题（一次聚合，不逐人查）。</li>
     * </ul>
     */
    private Set<Long> excludeForPlan(TrainPlan plan) {
        if ("student".equals(plan.getScope())) {
            return selectionService.acProblemIds(plan.getStudentId());
        }
        if ("class".equals(plan.getScope()) && plan.getClazzId() != null) {
            return selectionService.acProblemIdsByClazz(plan.getClazzId());
        }
        return Set.of();
    }

    private void appendShortageSuggestions(List<String> suggestions, TrainDirectionDTO dir,
                                           TrainPlan plan, List<TrainSelectionService.LessonDraft> drafts,
                                           int lessons, int per) {
        int got = 0;
        for (TrainSelectionService.LessonDraft d : drafts) {
            got += d.problemIds.size();
        }
        int need = lessons * per;
        if (got >= need) {
            return;
        }
        Set<Long> exclude = excludeForPlan(plan);
        long poolSize = selectionService.candidateCount(dir, exclude);
        List<String> tagNames = selectionService.tagNames(dir.getTagIds());
        int min = dir == null || dir.getDifficultyMin() == null ? 1 : dir.getDifficultyMin();
        int max = dir == null || dir.getDifficultyMax() == null ? 10 : dir.getDifficultyMax();
        StringBuilder sb = new StringBuilder();
        String excludeNote = "student".equals(plan.getScope())
                ? "已排除该生已 AC 的题" : "已排除班内任一成员已 AC 的题";
        sb.append("题量不足：本次需要 ").append(need).append(" 题，符合方向的可用题目仅 ")
                .append(poolSize).append(" 题（").append(excludeNote).append("）。");
        sb.append("建议新建题目，缺失方向：知识点「")
                .append(tagNames.isEmpty() ? "（未指定）" : String.join("、", tagNames))
                .append("」、难度 ").append(min).append("-").append(max).append("。");
        suggestions.add(sb.toString());
    }

    // ==================================================================
    // 持久化节点
    // ==================================================================

    private void persistNodes(Long planId, List<TrainSelectionService.LessonDraft> drafts, int baseSeq) {
        if (drafts == null) {
            return;
        }
        // 教学班上课时间：按班级排课，自动填每个课次的截止日期
        TrainPlan plan = planMapper.selectById(planId);
        java.util.Map<Integer, OffsetDateTime> autoDates = plan == null ? java.util.Map.of()
                : scheduleService.computeDeadlines(plan.getClazzId(), baseSeq + drafts.size() + 200);
        for (TrainSelectionService.LessonDraft d : drafts) {
            TrainNode node = new TrainNode();
            node.setPlanId(planId);
            node.setSeq(baseSeq + d.seq);
            node.setTitle(d.title);
            node.setTarget(d.target);
            node.setUnlock(TrainProgressService.UNLOCK_PREV_DONE);
            node.setStatus("draft");
            node.setDeadline(autoDates.get(baseSeq + d.seq));
            node.setCreatedAt(OffsetDateTime.now());
            node.setUpdatedAt(OffsetDateTime.now());
            nodeMapper.insert(node);

            int order = 0;
            for (Long pid : d.problemIds) {
                TrainNodeProblem np = new TrainNodeProblem();
                np.setNodeId(node.getId());
                np.setProblemId(pid);
                np.setRequired(true);
                np.setSortOrder(order++);
                np.setCreatedAt(OffsetDateTime.now());
                nodeProblemMapper.insert(np);
            }
        }
    }

    private void saveDirection(Long planId, TrainDirectionDTO dir, TrainIntentAnalysisVO analysis) {
        directionMapper.deleteById(planId);
        TrainDirection d = new TrainDirection();
        d.setPlanId(planId);
        d.setTagIds(writeTagIds(dir == null ? null : dir.getTagIds()));
        d.setDifficultyMin(dir == null || dir.getDifficultyMin() == null ? 1 : dir.getDifficultyMin());
        d.setDifficultyMax(dir == null || dir.getDifficultyMax() == null ? 10 : dir.getDifficultyMax());
        d.setDescription(dir == null ? null : dir.getDescription());
        d.setIntent(dir == null ? null : dir.getIntent());
        d.setAiAnalysis(analysis == null ? null : writeJson(analysis));
        d.setUpdatedAt(OffsetDateTime.now());
        directionMapper.insert(d);
    }

    private TrainPlanDetailVO toDetail(TrainPlan p, List<String> suggestions) {
        TrainPlanDetailVO vo = new TrainPlanDetailVO();
        vo.setId(p.getId());
        vo.setTitle(p.getTitle());
        vo.setScope(p.getScope());
        vo.setClazzId(p.getClazzId());
        vo.setClazzName(clazzName(p.getClazzId()));
        vo.setStudentId(p.getStudentId());
        vo.setStudentName(username(p.getStudentId()));
        vo.setStatus(p.getStatus());
        vo.setVersion(p.getVersion());
        vo.setSource(p.getSource());
        vo.setTeachStageId(p.getTeachStageId());
        if (p.getTeachStageId() != null) {
            vo.setTeachStageSeq(teachStageSeq(p.getTeachStageId()));
        }
        vo.setDirection(toDirectionDTO(directionMapper.selectById(p.getId())));
        for (TrainNode n : nodesOf(p.getId())) {
            vo.getNodes().add(toNodeVO(n));
        }
        if (suggestions != null) {
            vo.setSuggestions(suggestions);
        }
        vo.setVersions(versionsOf(p.getId()));
        if ("class".equals(p.getScope()) && p.getClazzId() != null) {
            List<TrainStudentSummaryVO> students = classStudents(p);
            vo.setStudents(students);
            int n = 0;
            for (TrainStudentSummaryVO s : students) {
                if (Boolean.TRUE.equals(s.getOverridden())) {
                    n++;
                }
            }
            vo.setOverriddenCount(n);
        } else {
            vo.setOverriddenCount(0);
        }
        vo.setIsTemplate(p.getIsTemplate());
        vo.setCreatedAt(p.getCreatedAt());
        vo.setUpdatedAt(p.getUpdatedAt());
        return vo;
    }

    /** 班级面板：全班学生 + 手动分配学生 + 「已单独调整」标记。 */
    private List<TrainStudentSummaryVO> classStudents(TrainPlan p) {
        List<TrainStudentSummaryVO> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Set<Long> overridden = overrideService.overriddenStudents(p.getId());

        // 1. 班级成员（class 范围时）
        if (p.getClazzId() != null) {
            for (Long uid : clazzService.studentUserIds(p.getClazzId())) {
                if (uid == null || seen.contains(uid)) continue;
                seen.add(uid);
                TrainStudentSummaryVO s = buildStudentSummary(uid, overridden, p.getId());
                s.setSource("class");
                out.add(s);
            }
        }

        // 2. 单人计划的学生
        if ("student".equals(p.getScope()) && p.getStudentId() != null && !seen.contains(p.getStudentId())) {
            seen.add(p.getStudentId());
            TrainStudentSummaryVO s = buildStudentSummary(p.getStudentId(), overridden, p.getId());
            s.setSource("direct");
            out.add(s);
        }

        // 3. 手动分配的学生
        List<TrainPlanStudent> manual = planStudentMapper.selectList(
                new LambdaQueryWrapper<TrainPlanStudent>().eq(TrainPlanStudent::getPlanId, p.getId()));
        for (TrainPlanStudent ps : manual) {
            if (ps.getStudentId() == null || seen.contains(ps.getStudentId())) continue;
            seen.add(ps.getStudentId());
            TrainStudentSummaryVO s = buildStudentSummary(ps.getStudentId(), overridden, p.getId());
            s.setSource("manual");
            out.add(s);
        }

        return out;
    }

    private TrainStudentSummaryVO buildStudentSummary(Long uid, Set<Long> overridden, Long planId) {
        TrainStudentSummaryVO s = new TrainStudentSummaryVO();
        s.setStudentId(uid);
        User u = userMapper.selectById(uid);
        if (u != null) {
            s.setUsername(u.getUsername());
            s.setRealname(u.getRealname());
        }
        s.setOverridden(overridden.contains(uid));
        s.setOverrideNodeCount(overrideService.overrideCount(planId, uid));
        return s;
    }

    /** 版本快照列表（含当前版本；按版本号倒序）。 */
    private List<TrainPlanVersionVO> versionsOf(Long planId) {
        List<TrainPlanVersion> list = versionMapper.selectList(new LambdaQueryWrapper<TrainPlanVersion>()
                .eq(TrainPlanVersion::getPlanId, planId)
                .orderByDesc(TrainPlanVersion::getVersion));
        List<TrainPlanVersionVO> out = new ArrayList<>();
        for (TrainPlanVersion v : list) {
            TrainPlanVersionVO vo = new TrainPlanVersionVO();
            vo.setId(v.getId());
            vo.setVersion(v.getVersion());
            vo.setReason(v.getReason());
            vo.setTodoId(v.getTodoId());
            vo.setCreatedBy(v.getCreatedBy());
            vo.setCreatedByName(username(v.getCreatedBy()));
            vo.setCreatedAt(v.getCreatedAt());
            List<Map<String, Object>> snap = readSnapshot(v.getSnapshot());
            vo.setNodeCount(snap.size());
            List<Integer> seqs = new ArrayList<>();
            for (Map<String, Object> s : snap) {
                Integer seq = asInt(s.get("seq"));
                if (seq != null) {
                    seqs.add(seq);
                }
            }
            vo.setSeqs(seqs);
            out.add(vo);
        }
        return out;
    }

    private List<Map<String, Object>> readSnapshot(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Map<String, Object>> list = objectMapper.readValue(json,
                    new TypeReference<List<Map<String, Object>>>() {
                    });
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static Integer asInt(Object o) {
        if (o instanceof Number n) {
            return n.intValue();
        }
        if (o instanceof String s && !s.isBlank()) {
            try {
                return Integer.parseInt(s.trim());
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private TrainNodeVO toNodeVO(TrainNode n) {
        List<TrainNodeProblem> nps = nodeProblemMapper.selectList(new LambdaQueryWrapper<TrainNodeProblem>()
                .eq(TrainNodeProblem::getNodeId, n.getId())
                .orderByAsc(TrainNodeProblem::getSortOrder).orderByAsc(TrainNodeProblem::getId));
        return toNodeVO(n, nps);
    }

    /** 用给定题目列表构造节点 VO（供班级面板合并后的节点复用）。 */
    private TrainNodeVO toNodeVO(TrainNode n, List<TrainNodeProblem> nps) {
        List<Long> ids = new ArrayList<>();
        for (TrainNodeProblem np : nps) {
            ids.add(np.getProblemId());
        }
        Map<Long, Problem> problems = new LinkedHashMap<>();
        if (!ids.isEmpty()) {
            for (Problem p : problemMapperBatch(ids)) {
                problems.put(p.getId(), p);
            }
        }
        Map<Long, List<String>> tags = selectionService.tagNamesOf(ids);
        TrainNodeVO vo = new TrainNodeVO();
        vo.setId(n.getId());
        vo.setSeq(n.getSeq());
        vo.setTitle(n.getTitle());
        vo.setTarget(n.getTarget());
        vo.setUnlock(n.getUnlock());
        vo.setStatus(n.getStatus());
        vo.setDeadline(n.getDeadline());
        for (TrainNodeProblem np : nps) {
            Problem p = problems.get(np.getProblemId());
            TrainNodeProblemVO pv = new TrainNodeProblemVO();
            pv.setId(np.getId());
            pv.setProblemId(np.getProblemId());
            pv.setRequired(np.getRequired());
            pv.setTarget(np.getTarget());
            pv.setSortOrder(np.getSortOrder());
            if (p != null) {
                pv.setPid(p.getPid());
                pv.setTitle(p.getTitle());
                pv.setDifficulty(p.getDifficulty());
            }
            pv.setTags(tags.getOrDefault(np.getProblemId(), List.of()));
            vo.getProblems().add(pv);
        }
        vo.setInsufficient(vo.getProblems().isEmpty());
        return vo;
    }

    private List<Problem> problemMapperBatch(List<Long> ids) {
        List<Problem> out = new ArrayList<>();
        for (Long id : ids) {
            Problem p = selectionService.getProblem(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    private List<TrainNode> nodesOf(Long planId) {
        return nodeMapper.selectList(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, planId)
                .orderByAsc(TrainNode::getSeq).orderByAsc(TrainNode::getId));
    }

    private Clazz requireClazz(Long id) {
        Clazz c = id == null ? null : clazzMapper.selectById(id);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            throw new ResourceNotFoundException("班级不存在: id=" + id);
        }
        return c;
    }

    // ---- 155：教学阶段辅助 ----

    private TeachPlanStage requireTeachStage(Long stageId) {
        TeachPlanStage s = stageId == null ? null : teachStageMapper.selectById(stageId);
        if (s == null) {
            throw new IllegalArgumentException("教学阶段不存在: id=" + stageId);
        }
        return s;
    }

    private Long boundTeachPlanId(Long clazzId) {
        if (clazzId == null) {
            return null;
        }
        ClazzTeachPlan bind = clazzTeachPlanMapper.selectOne(new LambdaQueryWrapper<ClazzTeachPlan>()
                .eq(ClazzTeachPlan::getClazzId, clazzId));
        return bind == null ? null : bind.getTeachPlanId();
    }

    /** 用教学阶段的默认参数补足方向/课量（教师已填的以教师为准）。 */
    private void applyStageDefaults(TrainDirectionDTO dir, TeachPlanStage stage) {
        if (dir == null || stage == null) {
            return;
        }
        if ((dir.getTagIds() == null || dir.getTagIds().isEmpty())) {
            List<Long> ids = readTagIds(stage.getTagIds());
            if (!ids.isEmpty()) {
                dir.setTagIds(ids);
            }
        }
        if (dir.getDifficultyMin() == null && stage.getDifficultyMin() != null) {
            dir.setDifficultyMin(stage.getDifficultyMin());
        }
        if (dir.getDifficultyMax() == null && stage.getDifficultyMax() != null) {
            dir.setDifficultyMax(stage.getDifficultyMax());
        }
        if ((dir.getDescription() == null || dir.getDescription().isBlank())
                && stage.getObjective() != null && !stage.getObjective().isBlank()) {
            dir.setDescription(stage.getObjective());
        }
        // 阶段只有教学目标、无知识点时，把目标当意向喂给 AI（否则会因「意向与标签都为空」被拒）
        boolean hasIntent = dir.getIntent() != null && !dir.getIntent().isBlank();
        boolean nowHasTags = dir.getTagIds() != null && !dir.getTagIds().isEmpty();
        if (!hasIntent && !nowHasTags && stage.getObjective() != null && !stage.getObjective().isBlank()) {
            dir.setIntent(stage.getObjective());
        }
    }

    private void upsertStageProgress(Long clazzId, Long teachPlanId, Integer stageSeq,
                                     Long trainPlanId, String status) {
        if (clazzId == null || teachPlanId == null || stageSeq == null) {
            return;
        }
        TeachStageProgress p = teachStageProgressMapper.selectOne(new LambdaQueryWrapper<TeachStageProgress>()
                .eq(TeachStageProgress::getClazzId, clazzId)
                .eq(TeachStageProgress::getTeachPlanId, teachPlanId)
                .eq(TeachStageProgress::getStageSeq, stageSeq));
        OffsetDateTime now = OffsetDateTime.now();
        if (p == null) {
            p = new TeachStageProgress();
            p.setClazzId(clazzId);
            p.setTeachPlanId(teachPlanId);
            p.setStageSeq(stageSeq);
            p.setTrainPlanId(trainPlanId);
            p.setStatus(status);
            p.setCreatedAt(now);
            p.setUpdatedAt(now);
            teachStageProgressMapper.insert(p);
        } else {
            p.setTrainPlanId(trainPlanId);
            p.setStatus(status);
            p.setUpdatedAt(now);
            teachStageProgressMapper.updateById(p);
        }
    }

    private Integer teachStageSeq(Long stageId) {
        if (stageId == null) {
            return null;
        }
        TeachPlanStage s = teachStageMapper.selectById(stageId);
        return s == null ? null : s.getSeq();
    }

    private String clazzName(Long clazzId) {
        if (clazzId == null) {
            return null;
        }
        Clazz c = clazzMapper.selectById(clazzId);
        return c == null ? null : c.getName();
    }

    private String username(Long userId) {
        if (userId == null) {
            return null;
        }
        User u = userMapper.selectById(userId);
        return u == null ? null : u.getUsername();
    }

    private String defaultTitle(String scope, Long clazzId, Long studentId) {
        if ("student".equals(scope)) {
            return "训练计划 · " + username(studentId);
        }
        return "训练计划 · " + clazzName(clazzId);
    }

    private String writeTagIds(List<Long> tagIds) {
        try {
            return objectMapper.writeValueAsString(tagIds == null ? List.of() : tagIds);
        } catch (Exception e) {
            return "[]";
        }
    }

    private TrainDirectionDTO toDirectionDTO(TrainDirection d) {
        TrainDirectionDTO vo = new TrainDirectionDTO();
        if (d == null) {
            return vo;
        }
        vo.setTagIds(readTagIds(d.getTagIds()));
        vo.setDifficultyMin(d.getDifficultyMin());
        vo.setDifficultyMax(d.getDifficultyMax());
        vo.setDescription(d.getDescription());
        vo.setIntent(d.getIntent());
        vo.setAnalysis(readAnalysis(d.getAiAnalysis()));
        return vo;
    }

    private TrainIntentAnalysisVO readAnalysis(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, TrainIntentAnalysisVO.class);
        } catch (Exception e) {
            return null;
        }
    }

    private String writeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            return null;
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

    private String normalizeScope(String scope) {
        if (scope == null) {
            throw new IllegalArgumentException("scope 不能为空（class / student）");
        }
        String s = scope.trim().toLowerCase();
        if (!"class".equals(s) && !"student".equals(s)) {
            throw new IllegalArgumentException("scope 只能是 class 或 student");
        }
        return s;
    }

    private String normalizeMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return "auto";
        }
        String m = mode.trim().toLowerCase();
        if (!"ai".equals(m) && !"rule".equals(m) && !"auto".equals(m)) {
            throw new IllegalArgumentException("mode 只能是 ai / rule / auto");
        }
        return m;
    }

    private static int clamp(Integer v, int def, int max) {
        if (v == null || v <= 0) {
            return def;
        }
        return Math.min(v, max);
    }

    /** 一次生成的中间结果。 */
    private static class GenerationResult {
        List<TrainSelectionService.LessonDraft> drafts = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();
        String effectiveMode = "rule";
        /** 实际使用的方向（意向解析后可能被丰富）。 */
        TrainDirectionDTO effectiveDirection;
        /** AI 意向解析结果（P4；回显给教师确认）。 */
        TrainIntentAnalysisVO intentAnalysis;
        /** AI 显式失败（不再自动回落，等教师确认改用规则模式）。 */
        boolean aiFailed = false;
    }
}
