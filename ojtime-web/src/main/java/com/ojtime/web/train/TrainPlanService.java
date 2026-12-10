package com.ojtime.web.train;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.train.dto.StudentTrainNodeVO;
import com.ojtime.web.train.dto.StudentTrainPlanVO;
import com.ojtime.web.train.dto.TrainClassProgressVO;
import com.ojtime.web.train.dto.TrainDirectionDTO;
import com.ojtime.web.train.dto.TrainGenTaskVO;
import com.ojtime.web.train.dto.TrainGenerateRequest;
import com.ojtime.web.train.dto.TrainIntentAnalysisVO;
import com.ojtime.web.train.dto.TrainNodeCreateRequest;
import com.ojtime.web.train.dto.TrainNodeProblemVO;
import com.ojtime.web.train.dto.TrainNodeUpdateRequest;
import com.ojtime.web.train.dto.TrainNextStageRequest;
import com.ojtime.web.train.dto.TrainNodeVO;
import com.ojtime.web.train.dto.TrainPlanCreateRequest;
import com.ojtime.web.train.dto.TrainPlanDetailVO;
import com.ojtime.web.train.dto.TrainPlanListItemVO;
import com.ojtime.web.train.dto.TrainPlanVersionVO;
import com.ojtime.web.train.dto.TrainVersionManagementVO;
import com.ojtime.web.train.dto.TrainRollbackRequest;
import com.ojtime.web.train.dto.TrainStudentGenerateRequest;
import com.ojtime.web.train.dto.TrainStudentOverrideRequest;
import com.ojtime.web.train.dto.TrainStudentOverrideVO;
import com.ojtime.web.train.dto.TrainStudentSummaryVO;
import com.ojtime.web.train.entity.TrainDirection;
import com.ojtime.web.train.entity.TrainGenTask;
import com.ojtime.web.train.entity.TrainNode;
import com.ojtime.web.train.entity.TrainNodeProblem;
import com.ojtime.web.train.entity.TrainPlan;
import com.ojtime.web.train.entity.TrainPlanVersion;
import com.ojtime.web.train.entity.TrainPlanStudent;
import com.ojtime.web.train.mapper.TrainDirectionMapper;
import com.ojtime.web.train.mapper.TrainGenTaskMapper;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 训练计划服务（P1）：建草稿（AI/规则选题）→ 预览改题 → 生效/归档/删除；学生端只读。
 *
 * <p>权限：教师只能管自己创建的计划；Owner / 管理员全量。{@code train.manage} 建/改，
 * {@code train.view.staff} 查看他人计划。学生端 {@code /my} 仅返回针对自己的生效计划。</p>
 */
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
    private final RoleService roleService;
    private final TrainProgressService progressService;
    private final TrainOverrideService overrideService;
    private final TrainAiIntentService aiIntentService;
    private final ObjectMapper objectMapper;
    private final TrainGenTaskMapper genTaskMapper;
    private final java.util.concurrent.Executor aiTaskExecutor;
    /** 155：教学阶段 / 班级挂载 / 阶段进度（按教学计划建训练用）。 */
    private final TeachPlanStageMapper teachStageMapper;
    private final ClazzTeachPlanMapper clazzTeachPlanMapper;
    private final TeachStageProgressMapper teachStageProgressMapper;
    /** 站内信（逾期一键提醒用）。 */
    private final com.ojtime.web.message.MessageService messageService;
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
                            RoleService roleService,
                            TrainProgressService progressService,
                            TrainOverrideService overrideService,
                            TrainAiIntentService aiIntentService,
                            ObjectMapper objectMapper,
                            TrainGenTaskMapper genTaskMapper,
                            @org.springframework.beans.factory.annotation.Qualifier("aiTaskExecutor") java.util.concurrent.Executor aiTaskExecutor,
                            TeachPlanStageMapper teachStageMapper,
                            ClazzTeachPlanMapper clazzTeachPlanMapper,
                            TeachStageProgressMapper teachStageProgressMapper,
                            com.ojtime.web.message.MessageService messageService,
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
        this.roleService = roleService;
        this.progressService = progressService;
        this.overrideService = overrideService;
        this.aiIntentService = aiIntentService;
        this.objectMapper = objectMapper;
        this.genTaskMapper = genTaskMapper;
        this.aiTaskExecutor = aiTaskExecutor;
        this.teachStageMapper = teachStageMapper;
        this.clazzTeachPlanMapper = clazzTeachPlanMapper;
        this.teachStageProgressMapper = teachStageProgressMapper;
        this.messageService = messageService;
        this.scheduleService = scheduleService;
    }

    // ==================================================================
    // 列表 / 详情
    // ==================================================================

    public List<TrainPlanListItemVO> list() {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可查看训练计划");
        LambdaQueryWrapper<TrainPlan> qw = new LambdaQueryWrapper<>();
        qw.eq(TrainPlan::getDeleted, false);
        qw.and(w -> w.isNull(TrainPlan::getIsTemplate).or().eq(TrainPlan::getIsTemplate, false));
        if (!isFullAccess(cu)) {
            qw.eq(TrainPlan::getOwnerTeacherId, cu.id());
        }
        qw.orderByDesc(TrainPlan::getUpdatedAt).orderByDesc(TrainPlan::getId);
        List<TrainPlanListItemVO> out = new ArrayList<>();
        for (TrainPlan p : planMapper.selectList(qw)) {
            TrainPlanListItemVO vo = toListItem(p);
            // 最近一次生成任务（用于列表展示 生成中/查看生成结果）
            TrainGenTask last = genTaskMapper.selectOne(new LambdaQueryWrapper<TrainGenTask>()
                    .eq(TrainGenTask::getPlanId, p.getId())
                    .orderByDesc(TrainGenTask::getId)
                    .last("LIMIT 1"));
            if (last != null) {
                vo.setGenStatus(last.getStatus());
                vo.setGenTaskId(last.getId());
            }
            out.add(vo);
        }
        return out;
    }

    public TrainPlanDetailVO detail(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan p = requirePlan(id);
        requireOwnerOrStaff(p, cu);
        return toDetail(p, null);
    }

    // ==================================================================
    // 模板 / 复制
    // ==================================================================

    /** 模板列表（is_template=true）。 */
    public List<TrainPlanListItemVO> listTemplates() {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可查看训练计划模板");
        LambdaQueryWrapper<TrainPlan> qw = new LambdaQueryWrapper<>();
        qw.eq(TrainPlan::getDeleted, false);
        qw.eq(TrainPlan::getIsTemplate, true);
        if (!isFullAccess(cu)) {
            // 模板：自己的 + 全站公开的（目前都可见，便于共享）
            // 暂时所有教师都能看所有模板，方便共享
        }
        qw.orderByDesc(TrainPlan::getUpdatedAt).orderByDesc(TrainPlan::getId);
        List<TrainPlanListItemVO> out = new ArrayList<>();
        for (TrainPlan p : planMapper.selectList(qw)) {
            out.add(toListItem(p));
        }
        return out;
    }

    /** 保存为模板：把现有计划标记为模板（复制一份存为模板，原计划不变）。 */
    @Transactional
    public TrainPlanDetailVO saveAsTemplate(Long planId, String templateTitle) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可保存模板");
        TrainPlan src = requirePlan(planId);
        requireOwnerOrStaff(src, cu);
        String title = (templateTitle != null && !templateTitle.isBlank()) ? templateTitle : src.getTitle() + "（模板）";
        TrainPlan tpl = copyPlanInternal(src, title, cu.id(), src.getScope(), src.getClazzId(), src.getStudentId(), true);
        return toDetail(tpl, null);
    }

    /** 直接复制一个计划（学生不复制）。 */
    @Transactional
    public TrainPlanDetailVO copyPlan(Long planId, String newTitle, Long clazzId, Long studentId) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可复制训练计划");
        TrainPlan src = requirePlan(planId);
        requireOwnerOrStaff(src, cu);
        String title = (newTitle != null && !newTitle.isBlank()) ? newTitle : src.getTitle() + "（副本）";
        // 复制时按参数调整 scope/clazz/student
        String scope = src.getScope();
        Long cid = src.getClazzId();
        Long sid = src.getStudentId();
        if (clazzId != null) {
            scope = "class";
            cid = clazzId;
            sid = null;
        } else if (studentId != null) {
            scope = "student";
            sid = studentId;
            cid = null;
        }
        TrainPlan copy = copyPlanInternal(src, title, cu.id(), scope, cid, sid, false);
        return toDetail(copy, null);
    }

    /** 从模板创建新计划。 */
    @Transactional
    public TrainPlanDetailVO createFromTemplate(Long templateId, String title, Long clazzId, Long studentId) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可从模板创建训练计划");
        TrainPlan tpl = requirePlan(templateId);
        if (!Boolean.TRUE.equals(tpl.getIsTemplate())) {
            throw new IllegalArgumentException("该计划不是模板");
        }
        // 模板谁都可以用（不校验 owner）
        String planTitle = (title != null && !title.isBlank()) ? title : tpl.getTitle();
        String scope = tpl.getScope();
        Long cid = tpl.getClazzId();
        Long sid = tpl.getStudentId();
        if (clazzId != null) {
            scope = "class";
            cid = clazzId;
            sid = null;
        } else if (studentId != null) {
            scope = "student";
            sid = studentId;
            cid = null;
        }
        TrainPlan plan = copyPlanInternal(tpl, planTitle, cu.id(), scope, cid, sid, false);
        return toDetail(plan, null);
    }

    /**
     * 内部复制逻辑：复制 plan + direction + node + node_problem，学生不复制。
     *
     * @param src 源计划
     * @param newTitle 新标题
     * @param ownerId 新 owner
     * @param scope 新 scope（null 则沿用源）
     * @param clazzId 新 clazzId（null 则沿用源）
     * @param studentId 新 studentId（null 则沿用源）
     * @param asTemplate 是否存为模板
     * @return 新计划
     */
    private TrainPlan copyPlanInternal(TrainPlan src, String newTitle, Long ownerId,
                                       String scope, Long clazzId, Long studentId,
                                       boolean asTemplate) {
        TrainPlan plan = new TrainPlan();
        plan.setTitle(newTitle);
        plan.setOwnerTeacherId(ownerId);
        plan.setScope(scope != null ? scope : src.getScope());
        plan.setClazzId(clazzId != null ? clazzId : src.getClazzId());
        plan.setStudentId(studentId != null ? studentId : src.getStudentId());
        plan.setStatus("draft"); // 复制出来都是草稿
        plan.setVersion(1);
        plan.setSource(src.getSource());
        plan.setTeachStageId(src.getTeachStageId());
        plan.setIsTemplate(asTemplate);
        plan.setDeleted(false);
        plan.setCreatedAt(OffsetDateTime.now());
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.insert(plan);

        // 复制 direction
        TrainDirection srcDir = directionMapper.selectById(src.getId());
        if (srcDir != null) {
            TrainDirection newDir = new TrainDirection();
            newDir.setPlanId(plan.getId());
            newDir.setTagIds(srcDir.getTagIds());
            newDir.setDifficultyMin(srcDir.getDifficultyMin());
            newDir.setDifficultyMax(srcDir.getDifficultyMax());
            newDir.setDescription(srcDir.getDescription());
            newDir.setIntent(srcDir.getIntent());
            newDir.setAiAnalysis(srcDir.getAiAnalysis());
            newDir.setUpdatedAt(OffsetDateTime.now());
            directionMapper.insert(newDir);
        }

        // 复制 nodes + node_problems
        List<TrainNode> srcNodes = nodesOf(src.getId());
        for (TrainNode srcNode : srcNodes) {
            TrainNode newNode = new TrainNode();
            newNode.setPlanId(plan.getId());
            newNode.setSeq(srcNode.getSeq());
            newNode.setTitle(srcNode.getTitle());
            newNode.setTarget(srcNode.getTarget());
            newNode.setUnlock(srcNode.getUnlock());
            newNode.setStatus("draft");
            newNode.setCreatedAt(OffsetDateTime.now());
            newNode.setUpdatedAt(OffsetDateTime.now());
            nodeMapper.insert(newNode);

            // 复制题目
            List<TrainNodeProblem> srcProblems = nodeProblemMapper.selectList(
                    new LambdaQueryWrapper<TrainNodeProblem>()
                            .eq(TrainNodeProblem::getNodeId, srcNode.getId())
                            .orderByAsc(TrainNodeProblem::getSortOrder).orderByAsc(TrainNodeProblem::getId));
            for (TrainNodeProblem sp : srcProblems) {
                TrainNodeProblem np = new TrainNodeProblem();
                np.setNodeId(newNode.getId());
                np.setProblemId(sp.getProblemId());
                np.setRequired(sp.getRequired());
                np.setTarget(sp.getTarget());
                np.setSortOrder(sp.getSortOrder());
                np.setCreatedAt(OffsetDateTime.now());
                nodeProblemMapper.insert(np);
            }
        }

        return plan;
    }

    // ==================================================================
    // 批量分配学生
    // ==================================================================

    /** 批量添加学生到训练计划（手动分配，班级计划追加，单人计划不支持）。 */
    @Transactional
    public List<TrainStudentSummaryVO> batchAssignStudents(Long planId, List<Long> studentIds) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可分配学生");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        if (studentIds == null || studentIds.isEmpty()) {
            return classStudents(plan);
        }
        OffsetDateTime now = OffsetDateTime.now();
        for (Long sid : studentIds) {
            if (sid == null) continue;
            // 去重：已在班级里或已手动分配的跳过
            if (isPlanMemberInternal(plan, sid)) continue;
            TrainPlanStudent ps = new TrainPlanStudent();
            ps.setPlanId(planId);
            ps.setStudentId(sid);
            ps.setCreatedAt(now);
            planStudentMapper.insert(ps);
        }
        return classStudents(plan);
    }

    /** 从训练计划移除手动分配的学生（班级成员不能通过此接口移除）。 */
    @Transactional
    public List<TrainStudentSummaryVO> removeAssignedStudent(Long planId, Long studentId) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可移除学生");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        planStudentMapper.delete(new LambdaQueryWrapper<TrainPlanStudent>()
                .eq(TrainPlanStudent::getPlanId, planId)
                .eq(TrainPlanStudent::getStudentId, studentId));
        return classStudents(plan);
    }

    /** 批量删除课次节点。 */
    @Transactional
    public TrainPlanDetailVO batchDeleteNodes(Long planId, List<Long> nodeIds) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可删除课次");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        if (nodeIds == null || nodeIds.isEmpty()) {
            return toDetail(plan, null);
        }
        // 检查是否为当前计划的节点
        List<TrainNode> allNodes = nodesOf(planId);
        Set<Long> validIds = new HashSet<>();
        for (TrainNode n : allNodes) validIds.add(n.getId());
        for (Long nid : nodeIds) {
            if (!validIds.contains(nid)) {
                throw new IllegalArgumentException("节点 " + nid + " 不属于该计划");
            }
        }
        for (Long nid : nodeIds) {
            nodeMapper.deleteById(nid);
        }
        // 重排 seq
        List<TrainNode> remaining = nodesOf(planId);
        for (int i = 0; i < remaining.size(); i++) {
            TrainNode n = remaining.get(i);
            n.setSeq(i + 1);
            n.setUpdatedAt(OffsetDateTime.now());
            nodeMapper.updateById(n);
        }
        return toDetail(plan, null);
    }

    // ==================================================================
    // 截止日期 / 批量顺延 / 逾期提醒（功能5-6）
    // ==================================================================

    /**
     * 单独调整某课次的截止日期。deadline 为 null / 空白 / "null" 时清除截止日期。
     */
    @Transactional
    public TrainPlanDetailVO setNodeDeadline(Long planId, Long nodeId, String deadline) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可调整截止日期");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        TrainNode node = nodeMapper.selectById(nodeId);
        if (node == null || !planId.equals(node.getPlanId())) {
            throw new ResourceNotFoundException("节点不存在: id=" + nodeId);
        }
        if (deadline == null || deadline.isBlank() || "null".equals(deadline)) {
            node.setDeadline(null);
        } else {
            node.setDeadline(OffsetDateTime.parse(deadline));
        }
        node.setUpdatedAt(OffsetDateTime.now());
        nodeMapper.updateById(node);
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        return toDetail(plan, null);
    }

    /**
     * 按班级上课时间重排计划节点日期。
     *
     * @param overwrite true=覆盖所有节点（含教师手动调过的）；false=只填 deadline 为空的节点
     * @return 受影响节点数
     */
    @Transactional
    public int applyClassSchedules(Long planId, boolean overwrite) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可调课");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        if (plan.getClazzId() == null) {
            throw new IllegalArgumentException("该计划未绑定班级，无法按上课时间排课");
        }
        if (!scheduleService.hasSchedules(plan.getClazzId())) {
            throw new IllegalArgumentException("该班级还没有配置上课时间，请先到班级编辑页添加");
        }
        List<TrainNode> nodes = nodeMapper.selectList(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, planId)
                .orderByAsc(TrainNode::getSeq));
        java.util.Map<Integer, OffsetDateTime> dl = scheduleService.computeDeadlines(plan.getClazzId(), nodes.size() + 200);
        int count = 0;
        for (TrainNode n : nodes) {
            if (n.getSeq() == null) {
                continue;
            }
            if (!overwrite && n.getDeadline() != null) {
                continue;
            }
            OffsetDateTime d = dl.get(n.getSeq());
            if (d == null) {
                continue;
            }
            n.setDeadline(d);
            n.setUpdatedAt(OffsetDateTime.now());
            nodeMapper.updateById(n);
            count++;
        }
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        return count;
    }

    /**
     * 批量顺延截止日期：从指定课次开始，往后所有课次的 deadline 往后推 days 天。
     * @param planId 计划 id
     * @param fromSeq 从第几课次开始（含），1-based；null 或 ≤0 表示全部顺延
     * @param days 顺延天数，正数=往后推，负数=往前移
     * @return 影响的课次数
     */
    @Transactional
    public int postponeDeadlines(Long planId, Integer fromSeq, int days) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可调课");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        int from = (fromSeq == null || fromSeq <= 0) ? 1 : fromSeq;
        List<TrainNode> nodes = nodeMapper.selectList(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, planId)
                .ge(TrainNode::getSeq, from)
                .orderByAsc(TrainNode::getSeq));
        int count = 0;
        for (TrainNode n : nodes) {
            if (n.getDeadline() != null) {
                n.setDeadline(n.getDeadline().plusDays(days));
                n.setUpdatedAt(OffsetDateTime.now());
                nodeMapper.updateById(n);
                count++;
            }
        }
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        return count;
    }

    /**
     * 给逾期学生一键发站内信提醒。
     * @param planId 计划 id
     * @param studentIds 指定学生 id 列表；空/null = 所有逾期学生
     * @return 成功发送的人数
     */
    @Transactional
    public int remindOverdueStudents(Long planId, List<Long> studentIds) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可发提醒");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);

        // 获取班级进度看板（含逾期状态）
        TrainClassProgressVO board = progressService.classProgressBoard(planId, "progress");
        List<Long> overdueIds = new ArrayList<>();
        Set<Long> filterSet = studentIds == null || studentIds.isEmpty() ? null : new HashSet<>(studentIds);
        for (var s : board.getStudents()) {
            if (Boolean.TRUE.equals(s.getOverdue())) {
                if (filterSet == null || filterSet.contains(s.getStudentId())) {
                    overdueIds.add(s.getStudentId());
                }
            }
        }

        if (overdueIds.isEmpty()) return 0;

        String planTitle = plan.getTitle() == null ? "训练计划" : plan.getTitle();
        String content = "【训练提醒】你在《" + planTitle + "》中的当前课次已超过截止日期，请尽快完成！\n" +
                "请及时提交，避免影响后续学习进度。";

        int sent = 0;
        for (Long sid : overdueIds) {
            try {
                messageService.sendAsUser(cu.id(), sid, content);
                sent++;
            } catch (Exception e) {
                // 单个失败不影响整体
            }
        }
        return sent;
    }

    // ==================================================================
    // 建草稿
    // ==================================================================

    @Transactional
    public TrainPlanDetailVO create(TrainPlanCreateRequest req) {
        return createInternal(req, null);
    }

    /**
     * 异步建计划（AI 生成放后台，避免 CF 100s 超时）。
     *
     * <p>同步部分只做「重校验 + 落占位草稿 + 建任务」并立即返回；AI 选题在后台线程跑完写回。
     * 同一教师同时仅允许 1 个生成任务（防连点烧 AI）。</p>
     *
     * @return 任务 VO（含 planId / taskId / status=running）
     */
    @Transactional
    public TrainGenTaskVO createAsync(TrainPlanCreateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可创建训练计划");
        // 同一教师同时仅 1 个 running 任务
        Long running = genTaskMapper.selectCount(new LambdaQueryWrapper<TrainGenTask>()
                .eq(TrainGenTask::getOwnerTeacherId, cu.id())
                .eq(TrainGenTask::getStatus, "running"));
        if (running != null && running > 0) {
            throw new IllegalStateException("已有一个训练计划正在生成中，请等它完成后再发起新的生成");
        }

        Prepared prep = prepare(req, cu);
        TrainPlan plan = prep.plan;
        planMapper.insert(plan);

        TrainGenTask task = new TrainGenTask();
        task.setPlanId(plan.getId());
        task.setOwnerTeacherId(cu.id());
        task.setStatus("running");
        task.setMode(prep.mode);
        task.setCreatedAt(OffsetDateTime.now());
        task.setUpdatedAt(OffsetDateTime.now());
        genTaskMapper.insert(task);

        final Long planId = plan.getId();
        final Long taskId = task.getId();
        final TrainPlan planRef = plan;
        final TrainDirectionDTO dir = prep.dir;
        final int lessons = prep.lessons;
        final int per = prep.per;
        final String mode = prep.mode;
        final TeachPlanStage stage = prep.stage;
        final Long teacherId = cu.id();
        // 必须等本事务提交后再丢后台：否则后台线程读不到未提交的 task/plan 行（"任务不存在"）。
        Runnable job = () -> runGenTask(taskId, planId, teacherId, planRef, dir, lessons, per, mode, stage);
        dispatchAfterCommit(job);

        TrainGenTaskVO vo = new TrainGenTaskVO();
        vo.setTaskId(taskId);
        vo.setPlanId(planId);
        vo.setStatus("running");
        vo.setPlanTitle(plan.getTitle());
        vo.setCreatedAt(task.getCreatedAt());
        vo.setUpdatedAt(task.getUpdatedAt());
        return vo;
    }

    /** 查询生成任务状态（前端轮询）。 */
    public TrainGenTaskVO genTask(Long taskId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainGenTask task = genTaskMapper.selectById(taskId);
        if (task == null) {
            throw new ResourceNotFoundException("生成任务不存在: id=" + taskId);
        }
        if (!isFullAccess(cu) && !cu.id().equals(task.getOwnerTeacherId())) {
            throw new org.springframework.security.access.AccessDeniedException("无权查看该生成任务");
        }
        TrainGenTaskVO vo = new TrainGenTaskVO();
        vo.setTaskId(task.getId());
        vo.setPlanId(task.getPlanId());
        vo.setStudentId(task.getStudentId());
        vo.setKind(task.getKind());
        vo.setStatus(task.getStatus());
        vo.setResultMode(task.getResultMode());
        vo.setError(task.getError());
        vo.setSuggestions(readSuggestions(task.getSuggestions()));
        vo.setParams(task.getParams());
        vo.setCreatedAt(task.getCreatedAt());
        vo.setUpdatedAt(task.getUpdatedAt());
        TrainPlan p = planMapper.selectById(task.getPlanId());
        if (p != null) {
            vo.setPlanTitle(p.getTitle());
        }
        return vo;
    }

    /** 后台执行 AI 生成；也用于「失败后改用规则模式重试」复用同一 task（重新置 running）。 */
    void runGenTask(Long taskId, Long planId, Long teacherId, TrainPlan plan, TrainDirectionDTO dir,
                    int lessons, int per, String mode, TeachPlanStage stage) {
        TrainGenTask task = genTaskMapper.selectById(taskId);
        if (task == null) {
            log.warn("训练生成任务不存在，跳过: taskId={}", taskId);
            return;
        }
        try {
            GenerationResult gen = generateDrafts(teacherId, plan, dir, lessons, per, mode);
            if (gen.aiFailed) {
                // AI 显式失败：不写节点，但计划草稿保留（前端可点「查看生成结果」看到失败态，再选规则模式重试）
                task.setStatus("done");
                task.setResultMode("ai_failed");
                task.setSuggestions(writeSuggestions(gen.suggestions));
                task.setError(firstOrNull(gen.suggestions));
                task.setUpdatedAt(OffsetDateTime.now());
                genTaskMapper.updateById(task);
                return;
            }
            saveDirection(planId, gen.effectiveDirection != null ? gen.effectiveDirection : dir, gen.intentAnalysis);
            persistNodes(planId, gen.drafts, 0);
            if (stage != null) {
                upsertStageProgress(plan.getClazzId(), stage.getPlanId(), stage.getSeq(), planId, "running");
            }
            List<String> suggestions = new ArrayList<>(gen.suggestions);
            appendShortageSuggestions(suggestions, dir, plan, gen.drafts, lessons, per);
            TrainPlan fresh = planMapper.selectById(planId);
            if (fresh != null) {
                fresh.setUpdatedAt(OffsetDateTime.now());
                planMapper.updateById(fresh);
            }
            task.setStatus("done");
            task.setResultMode(gen.effectiveMode);
            task.setSuggestions(writeSuggestions(suggestions));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        } catch (Exception e) {
            log.warn("训练生成任务失败: taskId={} err={}", taskId, e.getMessage());
            task.setStatus("failed");
            task.setError(safe(e.getMessage()));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        }
    }

    /** 对已有的「生成失败/ai_failed」任务按新模式重跑（复用同一 task，重新置 running）。 */
    @Transactional
    public TrainGenTaskVO retryGenTask(Long taskId, String mode) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可重新生成");
        TrainGenTask task = genTaskMapper.selectById(taskId);
        if (task == null) {
            throw new ResourceNotFoundException("生成任务不存在: id=" + taskId);
        }
        if (!isFullAccess(cu) && !cu.id().equals(task.getOwnerTeacherId())) {
            throw new org.springframework.security.access.AccessDeniedException("无权操作该生成任务");
        }
        if ("running".equals(task.getStatus())) {
            throw new IllegalStateException("该任务正在生成中");
        }
        TrainPlan plan = requirePlan(task.getPlanId());
        if (plan.getDeleted() != null && plan.getDeleted()) {
            throw new ResourceNotFoundException("计划已删除: id=" + task.getPlanId());
        }
        // 重跑前清空已生成的节点/方向（避免叠加）
        clearPlanContent(plan.getId());
        String useMode = normalizeMode(mode);
        TrainDirectionDTO dir = toDirectionDTO(directionMapper.selectById(plan.getId()));
        int lessons = DEFAULT_LESSONS;
        int per = DEFAULT_PER_LESSON;
        task.setStatus("running");
        task.setMode(useMode);
        task.setResultMode(null);
        task.setError(null);
        task.setSuggestions(null);
        task.setUpdatedAt(OffsetDateTime.now());
        genTaskMapper.updateById(task);

        final Long tid = task.getId();
        final Long pid = plan.getId();
        final Long teacherId = plan.getOwnerTeacherId();
        final String m = useMode;
        Runnable job = () -> runGenTask(tid, pid, teacherId, plan, dir, lessons, per, m, null);
        dispatchAfterCommit(job);

        TrainGenTaskVO vo = new TrainGenTaskVO();
        vo.setTaskId(tid);
        vo.setPlanId(pid);
        vo.setStatus("running");
        vo.setPlanTitle(plan.getTitle());
        vo.setCreatedAt(task.getCreatedAt());
        vo.setUpdatedAt(task.getUpdatedAt());
        return vo;
    }

    /** 清空计划下的节点/方向（重跑前用）。 */
    private void clearPlanContent(Long planId) {
        List<TrainNode> nodes = nodesOf(planId);
        for (TrainNode n : nodes) {
            nodeProblemMapper.delete(new LambdaQueryWrapper<TrainNodeProblem>()
                    .eq(TrainNodeProblem::getNodeId, n.getId()));
        }
        nodeMapper.delete(new LambdaQueryWrapper<TrainNode>().eq(TrainNode::getPlanId, planId));
        directionMapper.deleteById(planId);
    }

    /** create / createAsync 共用的前置校验 + 占位计划构造。 */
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

    /** 内部共用的建计划实现（asyncFlag 为 null 时沿用旧同步语义）。 */
    private TrainPlanDetailVO createInternal(TrainPlanCreateRequest req, Boolean asyncFlag) {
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

    private String writeSuggestions(List<String> list) {
        try {
            return objectMapper.writeValueAsString(list == null ? List.of() : list);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<String> readSuggestions(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static String firstOrNull(List<String> list) {
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    private static String safe(String s) {
        return s == null ? "未知错误" : s;
    }

    // ==================================================================
    // 重新生成 / 追加
    // ==================================================================

    @Transactional
    public TrainPlanDetailVO regenerate(Long id, TrainGenerateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(id);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        TrainDirection dir = directionMapper.selectById(id);
        TrainDirectionDTO dto = req != null && req.getDirection() != null ? req.getDirection() : toDirectionDTO(dir);
        boolean append = req != null && Boolean.TRUE.equals(req.getAppend());
        boolean applyToOverridden = req != null && Boolean.TRUE.equals(req.getApplyToOverridden());
        int lessons = clamp(req == null ? null : req.getLessonCount(), DEFAULT_LESSONS, MAX_LESSONS);
        int per = clamp(req == null ? null : req.getProblemsPerLesson(), DEFAULT_PER_LESSON, MAX_PER_LESSON);
        String mode = normalizeMode(req == null ? null : req.getMode());

        GenerationResult gen = generateDrafts(plan.getOwnerTeacherId(), plan, dto, lessons, per, mode);
        if (gen.aiFailed) {
            // AI 显式失败：不改动现有节点，返回失败态由教师确认是否改用规则模式
            TrainPlanDetailVO fail = toDetail(plan, gen.suggestions);
            fail.setMode("ai_failed");
            return fail;
        }

        int baseSeq = 0;
        if (append) {
            baseSeq = maxSeq(id);
        } else {
            // 整体重生成：生成成功后才清掉旧节点（失败时保持原状）
            clearNodes(id);
        }
        persistNodes(id, gen.drafts, baseSeq);
        if (gen.effectiveDirection != null) {
            saveDirection(id, gen.effectiveDirection, gen.intentAnalysis);
        }

        List<String> suggestions = new ArrayList<>(gen.suggestions);
        appendShortageSuggestions(suggestions,
                gen.effectiveDirection != null ? gen.effectiveDirection : dto, plan, gen.drafts, lessons, per);
        handleOverriddenOnClassChange(suggestions, plan, applyToOverridden);
        TrainPlanDetailVO vo = toDetail(plan, suggestions);
        vo.setMode(gen.effectiveMode);
        return vo;
    }

    /**
     * 异步「重新生成 / 追加节点」（避免 AI 慢导致 CF 524）。
     * 同步部分只做校验+落任务，立即返回 taskId；后台线程跑完写回节点。
     */
    @Transactional
    public TrainGenTaskVO regenerateAsync(Long id, TrainGenerateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(id);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        TrainGenTask task = new TrainGenTask();
        task.setPlanId(id);
        task.setKind("regen");
        task.setOwnerTeacherId(cu.id());
        task.setStatus("running");
        task.setMode(normalizeMode(req == null ? null : req.getMode()));
        task.setParams(writeJsonQuiet(req));
        task.setCreatedAt(OffsetDateTime.now());
        task.setUpdatedAt(OffsetDateTime.now());
        genTaskMapper.insert(task);

        final Long taskId = task.getId();
        final Long pid = id;
        Runnable job = () -> runRegenerateTask(taskId, pid);
        dispatchAfterCommit(job);

        TrainGenTaskVO vo = new TrainGenTaskVO();
        vo.setTaskId(taskId);
        vo.setPlanId(id);
        vo.setKind("regen");
        vo.setStatus("running");
        vo.setPlanTitle(plan.getTitle());
        vo.setCreatedAt(task.getCreatedAt());
        vo.setUpdatedAt(task.getUpdatedAt());
        return vo;
    }

    /** 后台执行「重新生成 / 追加节点」。 */
    void runRegenerateTask(Long taskId, Long planId) {
        TrainGenTask task = genTaskMapper.selectById(taskId);
        if (task == null) {
            log.warn("重新生成任务不存在，跳过: taskId={}", taskId);
            return;
        }
        try {
            TrainPlan plan = planMapper.selectById(planId);
            if (plan == null || Boolean.TRUE.equals(plan.getDeleted())) {
                task.setStatus("failed");
                task.setError("训练计划不存在或已删除");
                task.setUpdatedAt(OffsetDateTime.now());
                genTaskMapper.updateById(task);
                return;
            }
            TrainGenerateRequest req = readJsonQuiet(task.getParams(), TrainGenerateRequest.class);
            TrainDirection dir = directionMapper.selectById(planId);
            TrainDirectionDTO dto = req != null && req.getDirection() != null ? req.getDirection() : toDirectionDTO(dir);
            boolean append = req != null && Boolean.TRUE.equals(req.getAppend());
            boolean applyToOverridden = req != null && Boolean.TRUE.equals(req.getApplyToOverridden());
            int lessons = clamp(req == null ? null : req.getLessonCount(), DEFAULT_LESSONS, MAX_LESSONS);
            int per = clamp(req == null ? null : req.getProblemsPerLesson(), DEFAULT_PER_LESSON, MAX_PER_LESSON);
            String mode = normalizeMode(req == null ? null : req.getMode());

            GenerationResult gen = generateDrafts(plan.getOwnerTeacherId(), plan, dto, lessons, per, mode);
            if (gen.aiFailed) {
                task.setStatus("done");
                task.setResultMode("ai_failed");
                task.setSuggestions(writeSuggestions(gen.suggestions));
                task.setError(firstOrNull(gen.suggestions));
                task.setUpdatedAt(OffsetDateTime.now());
                genTaskMapper.updateById(task);
                return;
            }
            int baseSeq = 0;
            if (append) {
                baseSeq = maxSeq(planId);
            } else {
                clearNodes(planId);
            }
            persistNodes(planId, gen.drafts, baseSeq);
            if (gen.effectiveDirection != null) {
                saveDirection(planId, gen.effectiveDirection, gen.intentAnalysis);
            }
            List<String> suggestions = new ArrayList<>(gen.suggestions);
            appendShortageSuggestions(suggestions,
                    gen.effectiveDirection != null ? gen.effectiveDirection : dto, plan, gen.drafts, lessons, per);
            handleOverriddenOnClassChange(suggestions, plan, applyToOverridden);
            TrainPlan fresh = planMapper.selectById(planId);
            if (fresh != null) {
                fresh.setUpdatedAt(OffsetDateTime.now());
                planMapper.updateById(fresh);
            }
            task.setStatus("done");
            task.setResultMode(gen.effectiveMode);
            task.setSuggestions(writeSuggestions(suggestions));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        } catch (Exception e) {
            log.warn("重新生成任务失败: taskId={} err={}", taskId, e.getMessage());
            task.setStatus("failed");
            task.setError(safe(e.getMessage()));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        }
    }

    // ==================================================================
    // 下一阶段生成（学情分析 + 教学计划下一阶段 → 生成预览）
    // ==================================================================

    /**
     * 异步生成下一阶段训练（基于本阶段学情 + 教学计划下一阶段）。
     * 生成结果存为预览，不立即生效；教师确认后再通过 applyNextStage 追加。
     */
    @Transactional
    public TrainGenTaskVO generateNextStageAsync(Long planId, TrainNextStageRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        // 找下一阶段
        TeachPlanStage nextStage = findNextStage(plan);
        if (nextStage == null) {
            throw new IllegalStateException("当前训练计划没有关联的教学计划下一阶段（可能已是最后一阶段，或未关联教学计划）");
        }

        TrainGenTask task = new TrainGenTask();
        task.setPlanId(planId);
        task.setKind("next_stage");
        task.setOwnerTeacherId(cu.id());
        task.setStatus("running");
        task.setMode(normalizeMode(req == null ? null : req.getMode()));
        task.setParams(writeJsonQuiet(req));
        task.setCreatedAt(OffsetDateTime.now());
        task.setUpdatedAt(OffsetDateTime.now());
        genTaskMapper.insert(task);

        final Long taskId = task.getId();
        final Long pid = planId;
        Runnable job = () -> runNextStageTask(taskId, pid);
        dispatchAfterCommit(job);

        TrainGenTaskVO vo = new TrainGenTaskVO();
        vo.setTaskId(taskId);
        vo.setPlanId(planId);
        vo.setKind("next_stage");
        vo.setStatus("running");
        vo.setPlanTitle(plan.getTitle());
        vo.setCreatedAt(task.getCreatedAt());
        vo.setUpdatedAt(task.getUpdatedAt());
        return vo;
    }

    /** 后台执行下一阶段生成：生成节点但只存预览（不落 plan 节点表）。 */
    void runNextStageTask(Long taskId, Long planId) {
        TrainGenTask task = genTaskMapper.selectById(taskId);
        if (task == null) {
            log.warn("下一阶段生成任务不存在，跳过: taskId={}", taskId);
            return;
        }
        try {
            TrainPlan plan = planMapper.selectById(planId);
            if (plan == null || Boolean.TRUE.equals(plan.getDeleted())) {
                task.setStatus("failed");
                task.setError("训练计划不存在或已删除");
                task.setUpdatedAt(OffsetDateTime.now());
                genTaskMapper.updateById(task);
                return;
            }

            TrainNextStageRequest req = readJsonQuiet(task.getParams(), TrainNextStageRequest.class);
            TeachPlanStage nextStage = findNextStage(plan);
            if (nextStage == null) {
                task.setStatus("failed");
                task.setError("找不到下一阶段");
                task.setUpdatedAt(OffsetDateTime.now());
                genTaskMapper.updateById(task);
                return;
            }

            // 从下一阶段构造方向
            TrainDirectionDTO dir = buildDirectionFromStage(nextStage, plan);

            int lessons = req != null && req.getLessonCount() != null
                    ? clamp(req.getLessonCount(), 1, MAX_LESSONS)
                    : (nextStage.getLessonCount() != null ? nextStage.getLessonCount() : DEFAULT_LESSONS);
            int per = req != null && req.getProblemsPerLesson() != null
                    ? clamp(req.getProblemsPerLesson(), 1, MAX_PER_LESSON)
                    : (nextStage.getProblemsPerLesson() != null ? nextStage.getProblemsPerLesson() : DEFAULT_PER_LESSON);
            String mode = normalizeMode(req == null ? null : req.getMode());

            GenerationResult gen = generateDrafts(plan.getOwnerTeacherId(), plan, dir, lessons, per, mode);

            // 把预览结果存回 task.params（追加 _preview 字段）
            Map<String, Object> resultMap = new LinkedHashMap<>();
            resultMap.put("request", req);
            resultMap.put("nextStageId", nextStage.getId());
            resultMap.put("nextStageTitle", nextStage.getTitle());
            resultMap.put("nextStageSeq", nextStage.getSeq());
            resultMap.put("lessons", lessons);
            resultMap.put("problemsPerLesson", per);

            // 预览节点（简化结构：seq, title, problemIds）
            List<Map<String, Object>> previewNodes = new ArrayList<>();
            for (var draft : gen.drafts) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("seq", draft.seq);
                m.put("title", draft.title);
                m.put("target", draft.target);
                m.put("problemIds", draft.problemIds);
                m.put("insufficient", draft.insufficient);
                previewNodes.add(m);
            }
            resultMap.put("previewNodes", previewNodes);

            List<String> suggestions = new ArrayList<>(gen.suggestions);
            appendShortageSuggestions(suggestions,
                    gen.effectiveDirection != null ? gen.effectiveDirection : dir,
                    plan, gen.drafts, lessons, per);

            task.setStatus("done");
            task.setResultMode(gen.aiFailed ? "ai_failed" : gen.effectiveMode);
            task.setSuggestions(writeSuggestions(suggestions));
            task.setError(gen.aiFailed ? firstOrNull(gen.suggestions) : null);
            // 把预览数据存 params（请求参数在上一步已存，这里整体覆盖为完整结果）
            task.setParams(writeJsonQuiet(resultMap));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        } catch (Exception e) {
            log.warn("下一阶段生成任务失败: taskId={} err={}", taskId, e.getMessage());
            task.setStatus("failed");
            task.setError(safe(e.getMessage()));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        }
    }

    /**
     * 应用「下一阶段」预览结果：把预览节点追加为新的课次。
     * 教师确认预览后调用。
     */
    @Transactional
    public TrainPlanDetailVO applyNextStage(Long planId, Long taskId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        TrainGenTask task = genTaskMapper.selectById(taskId);
        if (task == null || !planId.equals(task.getPlanId())) {
            throw new ResourceNotFoundException("生成任务不存在");
        }
        if (!"done".equals(task.getStatus())) {
            throw new IllegalStateException("生成任务尚未完成，无法应用");
        }
        if (!"next_stage".equals(task.getKind())) {
            throw new IllegalStateException("该任务不是下一阶段生成任务");
        }

        // 从 params 中读取预览节点
        Map<String, Object> result = readJsonQuietMap(task.getParams());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> previewNodes = (List<Map<String, Object>>) result.get("previewNodes");
        if (previewNodes == null || previewNodes.isEmpty()) {
            throw new IllegalStateException("预览数据为空");
        }

        // 转换为 LessonDraft 并持久化
        List<TrainSelectionService.LessonDraft> drafts = new ArrayList<>();
        for (var m : previewNodes) {
            TrainSelectionService.LessonDraft d = new TrainSelectionService.LessonDraft();
            d.seq = ((Number) m.get("seq")).intValue();
            d.title = (String) m.get("title");
            d.target = (String) m.get("target");
            @SuppressWarnings("unchecked")
            List<Object> pids = (List<Object>) m.get("problemIds");
            if (pids != null) {
                for (Object pid : pids) {
                    d.problemIds.add(((Number) pid).longValue());
                }
            }
            d.insufficient = Boolean.TRUE.equals(m.get("insufficient"));
            drafts.add(d);
        }

        boolean applyToOverridden = false;
        Object reqObj = result.get("request");
        if (reqObj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> reqMap = (Map<String, Object>) reqObj;
            applyToOverridden = Boolean.TRUE.equals(reqMap.get("applyToOverridden"));
        }

        int baseSeq = maxSeq(planId);
        persistNodes(planId, drafts, baseSeq);

        // 同步更新 teachStageId 到下一阶段
        Object nextStageId = result.get("nextStageId");
        if (nextStageId != null) {
            plan.setTeachStageId(((Number) nextStageId).longValue());
            plan.setUpdatedAt(OffsetDateTime.now());
            planMapper.updateById(plan);
        }

        List<String> suggestions = new ArrayList<>();
        // 处理覆盖学生
        handleOverriddenOnClassChange(suggestions, plan, applyToOverridden);

        return detail(planId);
    }

    /** 根据训练计划的 teachStageId 找到教学计划的下一阶段。 */
    private TeachPlanStage findNextStage(TrainPlan plan) {
        if (plan.getTeachStageId() == null || !"teach_plan".equals(plan.getSource())) {
            return null;
        }
        TeachPlanStage current = teachStageMapper.selectById(plan.getTeachStageId());
        if (current == null || current.getPlanId() == null) {
            return null;
        }
        // 找同一教学计划里 seq = current.seq + 1 的阶段
        return teachStageMapper.selectOne(new LambdaQueryWrapper<TeachPlanStage>()
                .eq(TeachPlanStage::getPlanId, current.getPlanId())
                .eq(TeachPlanStage::getSeq, current.getSeq() == null ? 1 : current.getSeq() + 1)
                .last("LIMIT 1"));
    }

    /** 从教学阶段构造训练方向 DTO。 */
    private TrainDirectionDTO buildDirectionFromStage(TeachPlanStage stage, TrainPlan plan) {
        TrainDirectionDTO dir = new TrainDirectionDTO();
        dir.setDescription(stage.getObjective());
        dir.setDifficultyMin(stage.getDifficultyMin());
        dir.setDifficultyMax(stage.getDifficultyMax());

        // tagIds 从 JSON 数组解析
        List<Long> tagIds = new ArrayList<>();
        if (stage.getTagIds() != null && !stage.getTagIds().isBlank()) {
            try {
                List<?> raw = objectMapper.readValue(stage.getTagIds(), List.class);
                for (Object o : raw) {
                    tagIds.add(((Number) o).longValue());
                }
            } catch (Exception ignored) {}
        }
        dir.setTagIds(tagIds);
        return dir;
    }

    private Map<String, Object> readJsonQuietMap(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String writeJsonQuiet(Object o) {
        if (o == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            return null;
        }
    }

    private <T> T readJsonQuiet(String json, Class<T> cls) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, cls);
        } catch (Exception e) {
            return null;
        }
    }

    // ==================================================================
    // 节点改题
    // ==================================================================

    @Transactional
    public TrainPlanDetailVO updateNode(Long planId, Long nodeId, TrainNodeUpdateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        TrainNode node = nodeMapper.selectById(nodeId);
        if (node == null || !planId.equals(node.getPlanId())) {
            throw new ResourceNotFoundException("节点不存在: id=" + nodeId);
        }
        if (req != null) {
            if (req.getTitle() != null) {
                node.setTitle(req.getTitle().trim());
            }
            if (req.getTarget() != null) {
                node.setTarget(req.getTarget().trim());
            }
            if (req.getUnlock() != null) {
                node.setUnlock(normalizeUnlock(req.getUnlock()));
            }
            if (req.getDeadline() != null) {
                node.setDeadline(req.getDeadline());
            }
        }
        node.setUpdatedAt(OffsetDateTime.now());
        nodeMapper.updateById(node);

        if (req != null && req.getProblems() != null) {
            nodeProblemMapper.delete(new LambdaQueryWrapper<TrainNodeProblem>()
                    .eq(TrainNodeProblem::getNodeId, nodeId));
            int order = 0;
            Set<Long> seen = new HashSet<>();
            for (TrainNodeUpdateRequest.NodeProblemItem it : req.getProblems()) {
                if (it == null || it.getProblemId() == null || !seen.add(it.getProblemId())) {
                    continue;
                }
                Problem p = selectionService.getProblem(it.getProblemId());
                if (p == null) {
                    throw new IllegalArgumentException("题目不存在或已删除: id=" + it.getProblemId());
                }
                TrainNodeProblem np = new TrainNodeProblem();
                np.setNodeId(nodeId);
                np.setProblemId(it.getProblemId());
                np.setRequired(it.getRequired() == null || it.getRequired());
                np.setTarget(it.getTarget());
                np.setSortOrder(order++);
                np.setCreatedAt(OffsetDateTime.now());
                nodeProblemMapper.insert(np);
            }
        }
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        List<String> suggestions = new ArrayList<>();
        boolean applyToOverridden = req != null && Boolean.TRUE.equals(req.getApplyToOverridden());
        handleOverriddenOnClassChange(suggestions, plan, applyToOverridden);
        return toDetail(plan, suggestions);
    }

    // ==================================================================
    // 节点增删移
    // ==================================================================

    /** 删除课次节点，删除后重排剩余节点 seq 为连续 1..N。 */
    @Transactional
    public TrainPlanDetailVO deleteNode(Long planId, Long nodeId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        TrainNode node = nodeMapper.selectById(nodeId);
        if (node == null || !planId.equals(node.getPlanId())) {
            throw new ResourceNotFoundException("节点不存在: id=" + nodeId);
        }

        nodeMapper.deleteById(nodeId);

        // 重排剩余节点 seq 为 1..N
        List<TrainNode> remaining = nodeMapper.selectList(
                new LambdaQueryWrapper<TrainNode>()
                        .eq(TrainNode::getPlanId, planId)
                        .orderByAsc(TrainNode::getSeq));
        int seq = 1;
        for (TrainNode n : remaining) {
            if (n.getSeq() != null && n.getSeq() == seq) {
                seq++;
                continue;
            }
            n.setSeq(seq++);
            n.setUpdatedAt(OffsetDateTime.now());
            nodeMapper.updateById(n);
        }

        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);

        List<String> suggestions = new ArrayList<>();
        handleOverriddenOnClassChange(suggestions, plan, false);
        return toDetail(plan, suggestions);
    }

    /** 新增课次节点，可指定插入位置（position 为 1-based seq），不传则追加到末尾。 */
    @Transactional
    public TrainPlanDetailVO addNode(Long planId, TrainNodeCreateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        List<TrainNode> existing = nodeMapper.selectList(
                new LambdaQueryWrapper<TrainNode>()
                        .eq(TrainNode::getPlanId, planId)
                        .orderByAsc(TrainNode::getSeq));
        int count = existing.size();

        int position;
        if (req == null || req.getPosition() == null || req.getPosition() <= 0) {
            position = count + 1;
        } else {
            position = Math.min(req.getPosition(), count + 1);
            position = Math.max(position, 1);
        }

        // 插入位置及之后的节点 seq + 1 顺延
        for (TrainNode n : existing) {
            if (n.getSeq() != null && n.getSeq() >= position) {
                n.setSeq(n.getSeq() + 1);
                n.setUpdatedAt(OffsetDateTime.now());
                nodeMapper.updateById(n);
            }
        }

        // 创建新节点
        TrainNode node = new TrainNode();
        node.setPlanId(planId);
        node.setSeq(position);
        String title = req == null ? null : req.getTitle();
        node.setTitle(title == null || title.isBlank() ? "新课次" : title.trim());
        String target = req == null ? null : req.getTarget();
        node.setTarget(target == null ? null : target.trim());
        String unlock = req == null ? null : req.getUnlock();
        node.setUnlock(unlock == null || unlock.isBlank()
                ? TrainProgressService.UNLOCK_PREV_DONE
                : normalizeUnlock(unlock));
        node.setStatus(plan.getStatus() == null || plan.getStatus().isBlank() ? "draft" : plan.getStatus());
        node.setDeadline(req == null ? null : req.getDeadline());
        node.setCreatedAt(OffsetDateTime.now());
        node.setUpdatedAt(OffsetDateTime.now());
        nodeMapper.insert(node);

        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);

        List<String> suggestions = new ArrayList<>();
        boolean applyToOverridden = req != null && Boolean.TRUE.equals(req.getApplyToOverridden());
        handleOverriddenOnClassChange(suggestions, plan, applyToOverridden);
        return toDetail(plan, suggestions);
    }

    /** 课次上移/下移（与相邻节点交换 seq）。direction = "up" | "down"。 */
    @Transactional
    public TrainPlanDetailVO moveNode(Long planId, Long nodeId, String direction) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        TrainNode node = nodeMapper.selectById(nodeId);
        if (node == null || !planId.equals(node.getPlanId())) {
            throw new ResourceNotFoundException("节点不存在: id=" + nodeId);
        }
        if (node.getSeq() == null) {
            return toDetail(plan, null);
        }

        int targetSeq;
        if ("up".equals(direction)) {
            targetSeq = node.getSeq() - 1;
        } else if ("down".equals(direction)) {
            targetSeq = node.getSeq() + 1;
        } else {
            throw new IllegalArgumentException("无效方向: " + direction);
        }
        if (targetSeq < 1) {
            // 已在最顶部，不操作
            return toDetail(plan, null);
        }

        // 找相邻节点
        TrainNode neighbor = nodeMapper.selectOne(
                new LambdaQueryWrapper<TrainNode>()
                        .eq(TrainNode::getPlanId, planId)
                        .eq(TrainNode::getSeq, targetSeq));
        if (neighbor == null) {
            // 无相邻节点（已在末尾），不操作
            return toDetail(plan, null);
        }

        // 两步交换：先把两个节点的 seq 设为临时负值，再写目标值，避免唯一约束冲突（当前表无唯一约束，仍保持稳妥）
        int tmp1 = -node.getSeq();
        int tmp2 = -targetSeq;
        node.setSeq(tmp1);
        node.setUpdatedAt(OffsetDateTime.now());
        nodeMapper.updateById(node);
        neighbor.setSeq(tmp2);
        neighbor.setUpdatedAt(OffsetDateTime.now());
        nodeMapper.updateById(neighbor);

        node.setSeq(targetSeq);
        node.setUpdatedAt(OffsetDateTime.now());
        nodeMapper.updateById(node);
        neighbor.setSeq(tmp1 * -1); // 即原 node.getSeq()
        neighbor.setUpdatedAt(OffsetDateTime.now());
        nodeMapper.updateById(neighbor);

        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);

        List<String> suggestions = new ArrayList<>();
        handleOverriddenOnClassChange(suggestions, plan, false);
        return toDetail(plan, suggestions);
    }

    // ==================================================================
    // 生效 / 归档 / 删除
    // ==================================================================

    @Transactional
    public TrainPlanDetailVO activate(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(id);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        if ("archived".equals(plan.getStatus())) {
            throw new IllegalArgumentException("已归档的计划不能直接生效");
        }
        long nodeCount = nodeMapper.selectCount(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, id));
        if (nodeCount == 0) {
            throw new IllegalArgumentException("计划还没有任何课次，无法生效");
        }
        plan.setStatus("active");
        plan.setActivatedAt(OffsetDateTime.now());
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        return toDetail(plan, null);
    }

    @Transactional
    public TrainPlanDetailVO archive(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(id);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        plan.setStatus("archived");
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        return toDetail(plan, null);
    }

    /** 取消归档：把已归档计划还原为草稿（误点归档后可自救）。 */
    @Transactional
    public TrainPlanDetailVO unarchive(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(id);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        if (!"archived".equals(plan.getStatus())) {
            throw new IllegalArgumentException("只有已归档的计划可以取消归档");
        }
        plan.setStatus("draft");
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        return toDetail(plan, null);
    }

    @Transactional
    public void delete(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(id);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        plan.setDeleted(true);
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
    }

    // ==================================================================
    // 学生端
    // ==================================================================

    public List<StudentTrainPlanVO> my() {
        CurrentUser cu = AuthUtils.requireUser();
        // 教师/管理员身份不参与学生端「我的训练」：
        // 教师常在 clazz_member 里（任课老师），若只按"班级成员"判定，会误把班级训练计划推给老师。
        if (roleService.isTeacherIdentity(cu.id())) {
            return new ArrayList<>();
        }
        List<Long> myClazz = clazzService.memberClazzIds(cu.id());
        LambdaQueryWrapper<TrainPlan> qw = new LambdaQueryWrapper<>();
        qw.eq(TrainPlan::getDeleted, false);
        qw.eq(TrainPlan::getStatus, "active");
        qw.and(w -> {
            w.and(w1 -> w1.eq(TrainPlan::getScope, "student").eq(TrainPlan::getStudentId, cu.id()));
            if (!myClazz.isEmpty()) {
                w.or(w2 -> w2.eq(TrainPlan::getScope, "class").in(TrainPlan::getClazzId, myClazz));
            }
        });
        qw.orderByDesc(TrainPlan::getUpdatedAt);
        List<StudentTrainPlanVO> out = new ArrayList<>();
        for (TrainPlan p : planMapper.selectList(qw)) {
            out.add(toStudentPlan(p, cu.id()));
        }
        return out;
    }

    // ==================================================================
    // 班级面板（P4）：全班基础 + 逐人覆盖
    // ==================================================================

    /** 某学生的有效方案（班级基础 ⊕ 个人覆盖）。 */
    public TrainStudentOverrideVO studentEffective(Long planId, Long studentId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireClassStudent(plan, studentId);
        return buildStudentVO(plan, studentId, null, null, null);
    }

    /** 保存某学生的个人覆盖（与班级基础 diff，只落「有差异」的行）。 */
    @Transactional
    public TrainStudentOverrideVO saveStudentOverride(Long planId, Long studentId, TrainStudentOverrideRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        requireClassStudent(plan, studentId);
        validateOverrideProblems(req);
        overrideService.save(planId, studentId, req);
        List<String> sug = new ArrayList<>();
        sug.add("已保存该生的个人覆盖（个人覆盖优先，班级基础变更不影响已单独调整的学生）。");
        return buildStudentVO(plan, studentId, null, sug, null);
    }

    /** 清除某学生的个人覆盖（回到纯继承）。 */
    @Transactional
    public TrainStudentOverrideVO clearStudentOverride(Long planId, Long studentId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        requireClassStudent(plan, studentId);
        overrideService.clear(planId, studentId);
        List<String> sug = new ArrayList<>();
        sug.add("已清除该生的个人覆盖，重新继承班级基础方案。");
        return buildStudentVO(plan, studentId, null, sug, null);
    }

    /** 为某学生单独生成方案（不改班级基础；落为该生覆盖）。 */
    @Transactional
    public TrainStudentOverrideVO generateForStudent(Long planId, Long studentId, TrainStudentGenerateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        requireClassStudent(plan, studentId);

        TrainDirectionDTO dir = req != null && req.getDirection() != null
                ? req.getDirection() : overrideService.effectiveDirection(plan, studentId);
        int lessons = clamp(req == null ? null : req.getLessonCount(), DEFAULT_LESSONS, MAX_LESSONS);
        int per = clamp(req == null ? null : req.getProblemsPerLesson(), DEFAULT_PER_LESSON, MAX_PER_LESSON);
        String mode = normalizeMode(req == null ? null : req.getMode());
        Set<Long> exclude = selectionService.acProblemIds(studentId);

        GenerationResult gen = selectDrafts(plan.getOwnerTeacherId(), dir, lessons, per, mode, exclude);
        if (gen.aiFailed) {
            return buildStudentVO(plan, studentId, "ai_failed", gen.suggestions, null);
        }
        if (gen.effectiveDirection != null) {
            overrideService.saveDirection(planId, studentId, gen.effectiveDirection);
        }
        List<TrainNode> nodes = new ArrayList<>();
        Map<Long, List<TrainNodeProblem>> probs = new LinkedHashMap<>();
        int tmpId = -1;
        for (TrainSelectionService.LessonDraft d : gen.drafts) {
            TrainNode n = new TrainNode();
            n.setId((long) tmpId--);
            n.setPlanId(planId);
            n.setSeq(d.seq);
            n.setTitle(d.title);
            n.setTarget(d.target);
            n.setUnlock(TrainProgressService.UNLOCK_PREV_DONE);
            n.setStatus("draft");
            nodes.add(n);
            List<TrainNodeProblem> ps = new ArrayList<>();
            int order = 0;
            for (Long pid : d.problemIds) {
                TrainNodeProblem np = new TrainNodeProblem();
                np.setNodeId(n.getId());
                np.setProblemId(pid);
                np.setRequired(true);
                np.setSortOrder(order++);
                ps.add(np);
            }
            probs.put(n.getId(), ps);
        }
        overrideService.replaceNodes(planId, studentId, nodes, probs);
        List<String> sug = new ArrayList<>(gen.suggestions);
        sug.add("已为该生单独生成方案并保存为个人覆盖（模式 " + gen.effectiveMode + "）。");
        return buildStudentVO(plan, studentId, gen.effectiveMode, sug, gen.intentAnalysis);
    }

    /**
     * 异步为某学生单独生成方案（避免 AI 慢导致 CF 524）。
     *
     * <p>同步部分只做校验 + 落任务，立即返回 taskId；后台线程跑 AI 后写回该生个人覆盖。</p>
     */
    @Transactional
    public TrainGenTaskVO generateForStudentAsync(Long planId, Long studentId, TrainStudentGenerateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);
        requireClassStudent(plan, studentId);

        TrainGenTask task = new TrainGenTask();
        task.setPlanId(planId);
        task.setStudentId(studentId);
        task.setKind("student");
        task.setOwnerTeacherId(cu.id());
        task.setStatus("running");
        task.setMode(normalizeMode(req == null ? null : req.getMode()));
        task.setParams(writeStudentParams(req));
        task.setCreatedAt(OffsetDateTime.now());
        task.setUpdatedAt(OffsetDateTime.now());
        genTaskMapper.insert(task);

        final Long taskId = task.getId();
        final Long pid = planId;
        final Long sid = studentId;
        Runnable job = () -> runStudentGenTask(taskId, pid, sid);
        dispatchAfterCommit(job);

        TrainGenTaskVO vo = new TrainGenTaskVO();
        vo.setTaskId(taskId);
        vo.setPlanId(planId);
        vo.setStudentId(studentId);
        vo.setKind("student");
        vo.setStatus("running");
        vo.setPlanTitle(plan.getTitle());
        vo.setCreatedAt(task.getCreatedAt());
        vo.setUpdatedAt(task.getUpdatedAt());
        return vo;
    }

    /** 后台执行「学生个人方案生成」。 */
    void runStudentGenTask(Long taskId, Long planId, Long studentId) {
        TrainGenTask task = genTaskMapper.selectById(taskId);
        if (task == null) {
            log.warn("学生方案生成任务不存在，跳过: taskId={}", taskId);
            return;
        }
        try {
            TrainPlan plan = planMapper.selectById(planId);
            if (plan == null || Boolean.TRUE.equals(plan.getDeleted())) {
                task.setStatus("failed");
                task.setError("训练计划不存在或已删除");
                task.setUpdatedAt(OffsetDateTime.now());
                genTaskMapper.updateById(task);
                return;
            }
            TrainStudentGenerateRequest req = readStudentParams(task.getParams());
            TrainDirectionDTO dir = req != null && req.getDirection() != null
                    ? req.getDirection() : overrideService.effectiveDirection(plan, studentId);
            int lessons = clamp(req == null ? null : req.getLessonCount(), DEFAULT_LESSONS, MAX_LESSONS);
            int per = clamp(req == null ? null : req.getProblemsPerLesson(), DEFAULT_PER_LESSON, MAX_PER_LESSON);
            String mode = normalizeMode(req == null ? null : req.getMode());
            Set<Long> exclude = selectionService.acProblemIds(studentId);

            GenerationResult gen = selectDrafts(plan.getOwnerTeacherId(), dir, lessons, per, mode, exclude);
            if (gen.aiFailed) {
                task.setStatus("done");
                task.setResultMode("ai_failed");
                task.setSuggestions(writeSuggestions(gen.suggestions));
                task.setError(firstOrNull(gen.suggestions));
                task.setUpdatedAt(OffsetDateTime.now());
                genTaskMapper.updateById(task);
                return;
            }
            if (gen.effectiveDirection != null) {
                overrideService.saveDirection(planId, studentId, gen.effectiveDirection);
            }
            List<TrainNode> nodes = new ArrayList<>();
            Map<Long, List<TrainNodeProblem>> probs = new LinkedHashMap<>();
            int tmpId = -1;
            for (TrainSelectionService.LessonDraft d : gen.drafts) {
                TrainNode n = new TrainNode();
                n.setId((long) tmpId--);
                n.setPlanId(planId);
                n.setSeq(d.seq);
                n.setTitle(d.title);
                n.setTarget(d.target);
                n.setUnlock(TrainProgressService.UNLOCK_PREV_DONE);
                n.setStatus("draft");
                nodes.add(n);
                List<TrainNodeProblem> ps = new ArrayList<>();
                int order = 0;
                for (Long pid : d.problemIds) {
                    TrainNodeProblem np = new TrainNodeProblem();
                    np.setNodeId(n.getId());
                    np.setProblemId(pid);
                    np.setRequired(true);
                    np.setSortOrder(order++);
                    ps.add(np);
                }
                probs.put(n.getId(), ps);
            }
            overrideService.replaceNodes(planId, studentId, nodes, probs);
            List<String> sug = new ArrayList<>(gen.suggestions);
            sug.add("已为该生单独生成方案并保存为个人覆盖（模式 " + gen.effectiveMode + "）。");
            task.setStatus("done");
            task.setResultMode(gen.effectiveMode);
            task.setSuggestions(writeSuggestions(sug));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        } catch (Exception e) {
            log.warn("学生方案生成任务失败: taskId={} err={}", taskId, e.getMessage());
            task.setStatus("failed");
            task.setError(safe(e.getMessage()));
            task.setUpdatedAt(OffsetDateTime.now());
            genTaskMapper.updateById(task);
        }
    }

    /** 事务提交后再丢后台（否则后台读不到未提交的 task 行）。 */
    private void dispatchAfterCommit(Runnable job) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            aiTaskExecutor.execute(job);
                        }
                    });
        } else {
            aiTaskExecutor.execute(job);
        }
    }

    private String writeStudentParams(TrainStudentGenerateRequest req) {
        if (req == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(req);
        } catch (Exception e) {
            return null;
        }
    }

    private TrainStudentGenerateRequest readStudentParams(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, TrainStudentGenerateRequest.class);
        } catch (Exception e) {
            return null;
        }
    }

    private TrainStudentOverrideVO buildStudentVO(TrainPlan plan, Long studentId, String mode,
                                                  List<String> suggestions, TrainIntentAnalysisVO analysis) {
        TrainOverrideService.MergedPlan merged = overrideService.merge(plan, studentId);
        TrainStudentOverrideVO vo = new TrainStudentOverrideVO();
        vo.setPlanId(plan.getId());
        vo.setStudentId(studentId);
        User u = userMapper.selectById(studentId);
        if (u != null) {
            vo.setUsername(u.getUsername());
            vo.setRealname(u.getRealname());
        }
        vo.setOverridden(overrideService.isOverridden(plan.getId(), studentId));
        vo.setMode(mode);
        TrainDirectionDTO dir = overrideService.effectiveDirection(plan, studentId);
        if (analysis != null) {
            dir.setAnalysis(analysis);
        }
        vo.setDirection(dir);
        for (TrainNode n : merged.nodes) {
            vo.getNodes().add(toNodeVO(n, merged.problems.getOrDefault(n.getId(), List.of())));
        }
        if (suggestions != null) {
            vo.setSuggestions(suggestions);
        }
        return vo;
    }

    private void requireClassStudent(TrainPlan plan, Long studentId) {
        if (!"class".equals(plan.getScope()) || plan.getClazzId() == null) {
            throw new IllegalArgumentException("仅班级计划支持「班级面板 / 逐人覆盖」");
        }
        if (studentId == null || userMapper.selectById(studentId) == null) {
            throw new IllegalArgumentException("学生不存在: id=" + studentId);
        }
        if (!clazzService.isMember(plan.getClazzId(), studentId)) {
            throw new IllegalArgumentException("该学生不在本计划的班级中");
        }
    }

    private void validateOverrideProblems(TrainStudentOverrideRequest req) {
        if (req == null || req.getNodes() == null) {
            return;
        }
        for (TrainStudentOverrideRequest.NodeOverride no : req.getNodes()) {
            if (no == null || no.getProblems() == null) {
                continue;
            }
            for (TrainStudentOverrideRequest.NodeProblem p : no.getProblems()) {
                if (p == null || p.getProblemId() == null) {
                    continue;
                }
                if (selectionService.getProblem(p.getProblemId()) == null) {
                    throw new IllegalArgumentException("题目不存在或已删除: id=" + p.getProblemId());
                }
            }
        }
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

    /**
     * 班级基础方案被改动后的收尾：若存在已单独调整的学生，按教师选择处理。
     * <ul>
     *   <li>{@code applyToOverridden=true}：<b>清除这些学生的个人覆盖，改为跟随新的班级基础</b>（返回「已跟随」提示）；</li>
     *   <li>否则（默认）：保持其现有覆盖，返回「未跟随」提示。</li>
     * </ul>
     */
    private void handleOverriddenOnClassChange(List<String> suggestions, TrainPlan plan, boolean applyToOverridden) {
        if (!"class".equals(plan.getScope()) || plan.getClazzId() == null) {
            return;
        }
        Set<Long> overridden = overrideService.overriddenStudents(plan.getId());
        if (overridden.isEmpty()) {
            return;
        }
        if (applyToOverridden) {
            overrideService.clearPlan(plan.getId());
            suggestions.add("已让 " + overridden.size() + " 名已单独调整的学生跟随本次班级基础调整（其个人覆盖已清除）。");
        } else {
            suggestions.add("有 " + overridden.size() + " 人已单独调整，本次班级基础方案变更未跟随（个人覆盖优先）。");
        }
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

    private void clearNodes(Long planId) {
        List<TrainNode> nodes = nodeMapper.selectList(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, planId));
        for (TrainNode n : nodes) {
            nodeProblemMapper.delete(new LambdaQueryWrapper<TrainNodeProblem>()
                    .eq(TrainNodeProblem::getNodeId, n.getId()));
        }
        nodeMapper.delete(new LambdaQueryWrapper<TrainNode>().eq(TrainNode::getPlanId, planId));
    }

    private int maxSeq(Long planId) {
        List<TrainNode> nodes = nodeMapper.selectList(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, planId));
        int max = 0;
        for (TrainNode n : nodes) {
            if (n.getSeq() != null && n.getSeq() > max) {
                max = n.getSeq();
            }
        }
        return max;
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

    // ==================================================================
    // 视图
    // ==================================================================

    private TrainPlanListItemVO toListItem(TrainPlan p) {
        TrainPlanListItemVO vo = new TrainPlanListItemVO();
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
        List<TrainNode> nodes = nodesOf(p.getId());
        int problems = 0;
        for (TrainNode n : nodes) {
            problems += problemCount(n.getId());
        }
        vo.setNodeCount(nodes.size());
        vo.setProblemCount(problems);
        vo.setIsTemplate(p.getIsTemplate());
        vo.setCreatedAt(p.getCreatedAt());
        vo.setUpdatedAt(p.getUpdatedAt());
        return vo;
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

    /** 内部判断某学生是否为计划成员（班级成员 + 手动分配 + 单人计划本人）。 */
    private boolean isPlanMemberInternal(TrainPlan plan, Long userId) {
        if (plan == null || userId == null) return false;
        if ("student".equals(plan.getScope()) && userId.equals(plan.getStudentId())) return true;
        if ("class".equals(plan.getScope()) && plan.getClazzId() != null
                && clazzService.isMember(plan.getClazzId(), userId)) return true;
        // 手动分配
        Long count = planStudentMapper.selectCount(
                new LambdaQueryWrapper<TrainPlanStudent>()
                        .eq(TrainPlanStudent::getPlanId, plan.getId())
                        .eq(TrainPlanStudent::getStudentId, userId));
        return count != null && count > 0;
    }

    // ==================================================================
    // 版本管理（功能8）
    // ==================================================================

    /** 版本管理信息：当前版本 + 历史 + 学生版本绑定。 */
    public TrainVersionManagementVO versionManagement(Long planId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);

        TrainVersionManagementVO vo = new TrainVersionManagementVO();
        vo.setPlanId(planId);
        vo.setPlanTitle(plan.getTitle());
        vo.setCurrentVersion(plan.getVersion() == null ? 1 : plan.getVersion());
        vo.setVersions(versionsOf(planId));

        // 学生版本绑定映射
        Map<Long, TrainPlanStudent> bindingMap = new HashMap<>();
        for (TrainPlanStudent ps : planStudentMapper.selectList(
                new LambdaQueryWrapper<TrainPlanStudent>().eq(TrainPlanStudent::getPlanId, planId))) {
            bindingMap.put(ps.getStudentId(), ps);
        }
        // 版本 id -> 版本号
        Map<Long, Integer> verIdToNum = new HashMap<>();
        for (TrainPlanVersion v : versionMapper.selectList(
                new LambdaQueryWrapper<TrainPlanVersion>().eq(TrainPlanVersion::getPlanId, planId))) {
            verIdToNum.put(v.getId(), v.getVersion());
        }

        int bound = 0, following = 0;
        for (TrainStudentSummaryVO s : classStudents(plan)) {
            TrainVersionManagementVO.StudentVersionRow row = new TrainVersionManagementVO.StudentVersionRow();
            row.setStudentId(s.getStudentId());
            row.setUsername(s.getUsername());
            row.setRealname(s.getRealname());
            TrainPlanStudent ps = bindingMap.get(s.getStudentId());
            if (ps != null && ps.getVersionId() != null) {
                row.setVersionId(ps.getVersionId());
                row.setVersion(verIdToNum.get(ps.getVersionId()));
                row.setBoundAt(ps.getCreatedAt());
                row.setLatest(Objects.equals(verIdToNum.get(ps.getVersionId()), vo.getCurrentVersion()));
                bound++;
            } else {
                row.setVersion(vo.getCurrentVersion());
                row.setLatest(true);
                following++;
            }
            vo.getStudents().add(row);
        }
        vo.setBoundStudentCount(bound);
        vo.setFollowingStudentCount(following);
        return vo;
    }

    /**
     * 修改计划后创建新版本快照（版本号 +1）。仅当计划已生效（有学生）时才建议调用。
     * @return 新版本号
     */
    @Transactional
    public int createPlanVersion(Long planId, String reason) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可创建版本");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);
        int v = (plan.getVersion() == null ? 1 : plan.getVersion()) + 1;
        plan.setVersion(v);
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);

        List<TrainNode> nodes = nodesOf(planId);
        TrainPlanVersion ver = new TrainPlanVersion();
        ver.setPlanId(planId);
        ver.setVersion(v);
        ver.setReason(reason == null || reason.isBlank() ? "计划调整" : reason);
        ver.setSnapshot(snapshotNodes(planId));
        ver.setNodeCount(nodes.size());
        ver.setCreatedBy(cu.id());
        ver.setCreatedAt(OffsetDateTime.now());
        versionMapper.insert(ver);
        return v;
    }

    /**
     * 把指定版本同步给已有学生（绑定版本），或不绑定（跟随最新）。
     * @param planId 计划 id
     * @param versionId 目标版本 id；null = 清除绑定（跟随最新）
     * @param studentIds 学生 id 列表；空/null = 全部学生
     * @return 更新的学生数
     */
    @Transactional
    public int syncVersionToStudents(Long planId, Long versionId, List<Long> studentIds) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE, "仅教师或管理员可同步版本");
        TrainPlan plan = requirePlan(planId);
        requireOwnerOrStaff(plan, cu);

        if (versionId != null) {
            TrainPlanVersion v = versionMapper.selectById(versionId);
            if (v == null || !planId.equals(v.getPlanId())) {
                throw new IllegalArgumentException("版本不存在或不属于该计划: id=" + versionId);
            }
        }

        // 确定目标学生集合
        Set<Long> targets = new HashSet<>();
        if (studentIds == null || studentIds.isEmpty()) {
            for (TrainStudentSummaryVO s : classStudents(plan)) {
                targets.add(s.getStudentId());
            }
        } else {
            targets.addAll(studentIds);
        }

        OffsetDateTime now = OffsetDateTime.now();
        int updated = 0;
        for (Long sid : targets) {
            if (sid == null) continue;
            TrainPlanStudent ps = planStudentMapper.selectOne(new LambdaQueryWrapper<TrainPlanStudent>()
                    .eq(TrainPlanStudent::getPlanId, planId)
                    .eq(TrainPlanStudent::getStudentId, sid)
                    .last("LIMIT 1"));
            if (ps == null) {
                // 班级成员无 train_plan_student 记录时，只处理有绑定需求的情况（versionId 非null才插入）
                if (versionId == null) continue;
                ps = new TrainPlanStudent();
                ps.setPlanId(planId);
                ps.setStudentId(sid);
                ps.setVersionId(versionId);
                ps.setCreatedAt(now);
                planStudentMapper.insert(ps);
                updated++;
                continue;
            }
            ps.setVersionId(versionId);
            planStudentMapper.updateById(ps);
            updated++;
        }
        return updated;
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

    // ==================================================================
    // 版本回滚（P3）
    // ==================================================================

    /**
     * 回滚计划到目标版本的快照内容：只回滚<b>未来课次</b>（seq ≥ 起始课次），当前/已过课次不动；
     * 回滚本身也生成一个新版本记录留痕（可再回滚）。
     */
    @Transactional
    public TrainPlanDetailVO rollback(Long id, TrainRollbackRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(id);
        requireOwnerOrStaff(plan, cu);
        requireManage(plan, cu);

        int currentVersion = plan.getVersion() == null ? 1 : plan.getVersion();
        // 定位目标版本
        Integer targetVersion = req == null ? null : req.getVersion();
        TrainPlanVersion target;
        if (targetVersion != null) {
            target = versionMapper.selectOne(new LambdaQueryWrapper<TrainPlanVersion>()
                    .eq(TrainPlanVersion::getPlanId, id)
                    .eq(TrainPlanVersion::getVersion, targetVersion)
                    .orderByDesc(TrainPlanVersion::getId)
                    .last("LIMIT 1"));
            if (target == null) {
                throw new IllegalArgumentException("目标版本不存在: v" + targetVersion);
            }
        } else {
            // 回滚到「上一版」：当前版本之前的最高版本快照
            target = versionMapper.selectOne(new LambdaQueryWrapper<TrainPlanVersion>()
                    .eq(TrainPlanVersion::getPlanId, id)
                    .lt(TrainPlanVersion::getVersion, currentVersion)
                    .orderByDesc(TrainPlanVersion::getVersion)
                    .last("LIMIT 1"));
            if (target == null) {
                throw new IllegalArgumentException("没有可回滚的历史版本（当前 v" + currentVersion + "）");
            }
        }

        // 起始课次：默认「下一课次」= 当前课次 + 1；当前课次不动
        int effectiveFrom = resolveRollbackFromSeq(plan, req);

        List<Map<String, Object>> snap = readSnapshot(target.getSnapshot());
        List<TrainNode> existing = nodesOf(id);

        // 1) 删除未来课次（seq >= effectiveFrom）
        for (TrainNode n : existing) {
            if (n.getSeq() != null && n.getSeq() >= effectiveFrom) {
                nodeProblemMapper.delete(new LambdaQueryWrapper<TrainNodeProblem>()
                        .eq(TrainNodeProblem::getNodeId, n.getId()));
                nodeMapper.deleteById(n.getId());
            }
        }
        // 2) 从快照重建未来课次
        int restored = 0;
        for (Map<String, Object> s : snap) {
            Integer seq = asInt(s.get("seq"));
            if (seq == null || seq < effectiveFrom) {
                continue;
            }
            TrainNode node = new TrainNode();
            node.setPlanId(id);
            node.setSeq(seq);
            node.setTitle((String) s.get("title"));
            node.setTarget((String) s.get("target"));
            Object unlock = s.get("unlock");
            node.setUnlock(unlock == null || String.valueOf(unlock).isBlank()
                    ? TrainProgressService.UNLOCK_PREV_DONE : String.valueOf(unlock));
            Object status = s.get("status");
            node.setStatus(status == null || String.valueOf(status).isBlank() ? "draft" : String.valueOf(status));
            node.setCreatedAt(OffsetDateTime.now());
            node.setUpdatedAt(OffsetDateTime.now());
            nodeMapper.insert(node);

            List<Map<String, Object>> ps = castMapList(s.get("problems"));
            List<Long> pids = castIdList(s.get("problemIds"));
            int order = 0;
            if (!ps.isEmpty()) {
                for (Map<String, Object> p : ps) {
                    Long pid = asLong(p.get("problemId"));
                    if (pid == null || selectionService.getProblem(pid) == null) {
                        continue;
                    }
                    TrainNodeProblem np = new TrainNodeProblem();
                    np.setNodeId(node.getId());
                    np.setProblemId(pid);
                    Object rq = p.get("required");
                    np.setRequired(rq == null || Boolean.parseBoolean(String.valueOf(rq)));
                    np.setTarget(p.get("target") == null ? null : String.valueOf(p.get("target")));
                    Integer so = asInt(p.get("sortOrder"));
                    np.setSortOrder(so == null ? order : so);
                    np.setCreatedAt(OffsetDateTime.now());
                    nodeProblemMapper.insert(np);
                    order++;
                }
            } else {
                for (Long pid : pids) {
                    if (selectionService.getProblem(pid) == null) {
                        continue;
                    }
                    TrainNodeProblem np = new TrainNodeProblem();
                    np.setNodeId(node.getId());
                    np.setProblemId(pid);
                    np.setRequired(true);
                    np.setSortOrder(order++);
                    np.setCreatedAt(OffsetDateTime.now());
                    nodeProblemMapper.insert(np);
                }
            }
            restored++;
        }

        // 3) 版本 +1 并写「回滚」快照留痕
        int v = currentVersion + 1;
        plan.setVersion(v);
        plan.setUpdatedAt(OffsetDateTime.now());
        planMapper.updateById(plan);
        TrainPlanVersion ver = new TrainPlanVersion();
        ver.setPlanId(id);
        ver.setVersion(v);
        ver.setReason("回滚到 v" + target.getVersion() + "（从第 " + effectiveFrom + " 次课起）");
        ver.setSnapshot(snapshotNodes(id));
        ver.setCreatedBy(cu.id());
        ver.setCreatedAt(OffsetDateTime.now());
        versionMapper.insert(ver);

        TrainPlanDetailVO vo = toDetail(plan, null);
        List<String> sug = new ArrayList<>();
        sug.add("已回滚到 v" + target.getVersion() + " 的快照内容：从第 " + effectiveFrom + " 次课起重建 "
                + restored + " 个课次（当前/已过课次未改动），生成新版本 v" + v + "。");
        vo.setSuggestions(sug);
        return vo;
    }

    private int resolveRollbackFromSeq(TrainPlan plan, TrainRollbackRequest req) {
        if (req != null && req.getFromSeq() != null && req.getFromSeq() > 0) {
            return req.getFromSeq();
        }
        // 默认：下一课次 = 当前课次 + 1
        if ("student".equals(plan.getScope()) && plan.getStudentId() != null) {
            return progressService.compute(plan, plan.getStudentId()).currentSeq + 1;
        }
        if ("class".equals(plan.getScope()) && plan.getClazzId() != null) {
            // 班级范围：取全班当前课次的最小值（最保险，绝不改动任何学生尚未完成/正在做的课次）
            int min = Integer.MAX_VALUE;
            List<Clazz> clazzes = List.of(requireClazz(plan.getClazzId()));
            for (Clazz c : clazzes) {
                for (Long uid : clazzService.studentUserIds(c.getId())) {
                    int cs = progressService.compute(plan, uid).currentSeq;
                    if (cs < min) {
                        min = cs;
                    }
                }
            }
            return min == Integer.MAX_VALUE ? 1 : min + 1;
        }
        return 1;
    }

    /** 计划节点快照（回滚留痕用；含 target 与每题 required）。 */
    private String snapshotNodes(Long planId) {
        List<TrainNode> nodes = nodesOf(planId);
        List<Map<String, Object>> arr = new ArrayList<>();
        for (TrainNode n : nodes) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nodeId", n.getId());
            m.put("seq", n.getSeq());
            m.put("title", n.getTitle());
            m.put("target", n.getTarget());
            m.put("unlock", n.getUnlock());
            m.put("status", n.getStatus());
            List<TrainNodeProblem> nps = nodeProblemMapper.selectList(new LambdaQueryWrapper<TrainNodeProblem>()
                    .eq(TrainNodeProblem::getNodeId, n.getId())
                    .orderByAsc(TrainNodeProblem::getSortOrder).orderByAsc(TrainNodeProblem::getId));
            List<Long> pids = new ArrayList<>();
            List<Map<String, Object>> ps = new ArrayList<>();
            for (TrainNodeProblem np : nps) {
                pids.add(np.getProblemId());
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("problemId", np.getProblemId());
                x.put("required", np.getRequired());
                x.put("target", np.getTarget());
                x.put("sortOrder", np.getSortOrder());
                ps.add(x);
            }
            m.put("problemIds", pids);
            m.put("problems", ps);
            arr.add(m);
        }
        try {
            return objectMapper.writeValueAsString(arr);
        } catch (Exception e) {
            return "[]";
        }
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

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castMapList(Object o) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (o instanceof List<?> list) {
            for (Object x : list) {
                if (x instanceof Map<?, ?> m) {
                    out.add((Map<String, Object>) m);
                }
            }
        }
        return out;
    }

    private static List<Long> castIdList(Object o) {
        List<Long> out = new ArrayList<>();
        if (o instanceof List<?> list) {
            for (Object x : list) {
                Long v = asLong(x);
                if (v != null) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private static Long asLong(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        if (o instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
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

    private StudentTrainPlanVO toStudentPlan(TrainPlan p, Long studentId) {
        TrainProgressService.Progress pr = progressService.compute(p, studentId);
        Set<Long> ac = progressService.acProblemIds(studentId);
        TrainOverrideService.MergedPlan merged = overrideService.merge(p, studentId);
        StudentTrainPlanVO vo = new StudentTrainPlanVO();
        vo.setId(p.getId());
        vo.setTitle(p.getTitle());
        vo.setScope(p.getScope());
        vo.setClazzId(p.getClazzId());
        vo.setClazzName(clazzName(p.getClazzId()));
        vo.setVersion(p.getVersion());
        vo.setTotalLessons(pr.totalLessons);
        vo.setCompletedLessons(pr.completedLessons);
        vo.setCurrentSeq(pr.currentSeq);
        for (TrainNode n : merged.nodes) {
            TrainNodeVO full = toNodeVO(n, merged.problems.getOrDefault(n.getId(), List.of()));
            TrainProgressService.NodeState st = pr.nodes.get(n.getId());
            StudentTrainNodeVO sv = new StudentTrainNodeVO();
            sv.setId(full.getId());
            sv.setSeq(full.getSeq());
            sv.setTitle(full.getTitle());
            sv.setTarget(full.getTarget());
            sv.setUnlock(full.getUnlock());
            sv.setProblems(full.getProblems());
            if (st != null) {
                sv.setStatus(st.status);
                sv.setCompleted(st.completed);
                sv.setLocked(st.locked);
                sv.setLockReason(st.lockReason);
            }
            for (TrainNodeProblemVO pv : sv.getProblems()) {
                pv.setSolved(ac.contains(pv.getProblemId()));
            }
            vo.getNodes().add(sv);
        }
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

    private long problemCount(Long nodeId) {
        Long c = nodeProblemMapper.selectCount(new LambdaQueryWrapper<TrainNodeProblem>()
                .eq(TrainNodeProblem::getNodeId, nodeId));
        return c == null ? 0 : c;
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private TrainPlan requirePlan(Long id) {
        TrainPlan p = id == null ? null : planMapper.selectById(id);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new ResourceNotFoundException("训练计划不存在: id=" + id);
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

    private boolean isFullAccess(CurrentUser cu) {
        return roleService.isOwner(cu.id()) || RolePermissions.isAdmin(cu.permissions());
    }

    /** 可见：创建者 / 员工（train.view.staff）/ 全量。 */
    private void requireOwnerOrStaff(TrainPlan p, CurrentUser cu) {
        if (isFullAccess(cu) || (p.getOwnerTeacherId() != null && p.getOwnerTeacherId().equals(cu.id()))) {
            return;
        }
        if (PermissionService.has(cu, PermKeys.TRAIN_VIEW_STAFF)) {
            return;
        }
        throw new AccessDeniedException("无权查看该训练计划");
    }

    /** 可写：创建者 / 全量（Owner、管理员）。 */
    private void requireManage(TrainPlan p, CurrentUser cu) {
        if (isFullAccess(cu) || (p.getOwnerTeacherId() != null && p.getOwnerTeacherId().equals(cu.id()))) {
            return;
        }
        throw new AccessDeniedException("只能管理自己创建的训练计划");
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

    private String normalizeUnlock(String unlock) {
        if (unlock == null || unlock.isBlank()) {
            return "none";
        }
        String u = unlock.trim();
        return u.length() > 64 ? u.substring(0, 64) : u;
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
