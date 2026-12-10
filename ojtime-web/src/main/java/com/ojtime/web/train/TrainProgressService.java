package com.ojtime.web.train;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.train.dto.TrainNodeAccessVO;
import com.ojtime.web.train.dto.TrainNodeProblemVO;
import com.ojtime.web.train.dto.TrainNodeStartVO;
import com.ojtime.web.train.entity.TrainNode;
import com.ojtime.web.train.entity.TrainNodeProblem;
import com.ojtime.web.train.entity.TrainNodeRelease;
import com.ojtime.web.train.entity.TrainPlan;
import com.ojtime.web.train.entity.TrainPlanStudent;
import com.ojtime.web.train.entity.TrainStudentOverride;
import com.ojtime.web.train.mapper.TrainNodeMapper;
import com.ojtime.web.train.mapper.TrainNodeProblemMapper;
import com.ojtime.web.train.mapper.TrainNodeReleaseMapper;
import com.ojtime.web.train.mapper.TrainPlanMapper;
import com.ojtime.web.train.mapper.TrainPlanStudentMapper;
import com.ojtime.web.train.mapper.TrainQueryMapper;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.OffsetDateTime;

/**
 * 学生进度：节点完成判定 + 解锁拦截（服务端）。
 *
 * <p>完成判定：该生在某节点的<b>必做题全部 AC</b> → completed；部分 AC → in_progress；否则 not_started。
 * 数据来自 {@code record}，不新建采集表。被跳过的节点不阻塞后续解锁。</p>
 *
 * <p>解锁：{@code train_node.unlock} 支持
 * {@code PREV_NODE_DONE}（默认，上一课次完成才解锁）/ {@code NONE}（不锁）。解锁按<b>该生</b>的完成情况判定；
 * 教师/管理员不受限。</p>
 */
@Service
public class TrainProgressService {

    public static final String UNLOCK_PREV_DONE = "PREV_NODE_DONE";
    public static final String UNLOCK_NONE = "NONE";

    private final TrainNodeMapper nodeMapper;
    private final TrainNodeProblemMapper nodeProblemMapper;
    private final TrainNodeReleaseMapper releaseMapper;
    private final TrainPlanMapper planMapper;
    private final TrainPlanStudentMapper planStudentMapper;
    private final TrainQueryMapper queryMapper;
    private final ClazzService clazzService;
    private final ClazzMapper clazzMapper;
    private final TrainSelectionService selectionService;
    private final TrainOverrideService overrideService;
    private final UserMapper userMapper;

    public TrainProgressService(TrainNodeMapper nodeMapper,
                                TrainNodeProblemMapper nodeProblemMapper,
                                TrainNodeReleaseMapper releaseMapper,
                                TrainPlanMapper planMapper,
                                TrainPlanStudentMapper planStudentMapper,
                                TrainQueryMapper queryMapper,
                                ClazzService clazzService,
                                ClazzMapper clazzMapper,
                                TrainSelectionService selectionService,
                                TrainOverrideService overrideService,
                                UserMapper userMapper) {
        this.nodeMapper = nodeMapper;
        this.nodeProblemMapper = nodeProblemMapper;
        this.releaseMapper = releaseMapper;
        this.planMapper = planMapper;
        this.planStudentMapper = planStudentMapper;
        this.queryMapper = queryMapper;
        this.clazzService = clazzService;
        this.clazzMapper = clazzMapper;
        this.selectionService = selectionService;
        this.overrideService = overrideService;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------
    // 完成 / 解锁
    // ------------------------------------------------------------------

    /** 计划某学生的进度（节点按 seq 排序；班级计划<strong>已合并个人覆盖</strong>）。 */
    public Progress compute(TrainPlan plan, Long studentId) {
        TrainOverrideService.MergedPlan merged = overrideService.merge(plan, studentId);
        List<TrainNode> nodes = merged.nodes;
        Map<Long, List<TrainNodeProblem>> problems = merged.problems;
        Set<Long> allProblemIds = new LinkedHashSet<>();
        for (List<TrainNodeProblem> list : problems.values()) {
            for (TrainNodeProblem np : list) {
                allProblemIds.add(np.getProblemId());
            }
        }
        Set<Long> acIds = studentId == null || allProblemIds.isEmpty()
                ? Set.of()
                : new LinkedHashSet<>(queryMapper.selectAcProblemIdsIn(studentId, new ArrayList<>(allProblemIds)));
        int releaseLimit = studentId == null || plan == null ? 0 : releaseLimit(plan.getId(), studentId);
        return build(nodes, problems, acIds, releaseLimit);
    }

    /** 某学生在某计划下的放行上限（全班放行 + 个人放行取 max；无则返回 0）。 */
    public int releaseLimit(Long planId, Long studentId) {
        if (planId == null || studentId == null) {
            return 0;
        }
        Integer v = releaseMapper.selectReleaseLimit(planId, studentId);
        return v == null ? 0 : v;
    }

    /** 纯计算：给定节点、题目、已 AC 集合，产出各节点状态与锁定态。
     * 向后兼容：无放行记录时行为不变（releaseLimit=0）。 */
    public Progress build(List<TrainNode> nodes, Map<Long, List<TrainNodeProblem>> problems, Set<Long> acIds) {
        return build(nodes, problems, acIds, 0);
    }

    /** 纯计算：给定节点、题目、已 AC 集合 + 放行上限，产出各节点状态与锁定态。
     * 放行上限 releaseLimit：seq ≤ releaseLimit 的节点即使 prev 未完成也不锁（教师放行）。
     * releaseLimit ≤ 0 表示无放行（纯按 prev_done 规则）。 */
    public Progress build(List<TrainNode> nodes, Map<Long, List<TrainNodeProblem>> problems, Set<Long> acIds,
                          int releaseLimit) {
        Progress p = new Progress();
        Map<Integer, Boolean> completedBySeq = new HashMap<>();
        List<TrainNode> ordered = new ArrayList<>(nodes);
        ordered.sort((a, b) -> {
            int sa = a.getSeq() == null ? 0 : a.getSeq();
            int sb = b.getSeq() == null ? 0 : b.getSeq();
            if (sa != sb) {
                return Integer.compare(sa, sb);
            }
            return Long.compare(a.getId(), b.getId());
        });

        for (TrainNode n : ordered) {
            boolean skipped = "skipped".equals(n.getStatus());
            List<TrainNodeProblem> list = problems.getOrDefault(n.getId(), List.of());
            List<Long> required = new ArrayList<>();
            int solvedAny = 0;
            for (TrainNodeProblem np : list) {
                if (np.getRequired() == null || Boolean.TRUE.equals(np.getRequired())) {
                    required.add(np.getProblemId());
                }
                if (acIds.contains(np.getProblemId())) {
                    solvedAny++;
                }
            }
            if (required.isEmpty() && !list.isEmpty()) {
                for (TrainNodeProblem np : list) {
                    required.add(np.getProblemId());
                }
            }
            int solvedReq = 0;
            for (Long id : required) {
                if (acIds.contains(id)) {
                    solvedReq++;
                }
            }
            boolean completed = skipped || (!required.isEmpty() && solvedReq == required.size());
            String status;
            if (skipped) {
                status = "skipped";
            } else if (completed) {
                status = "completed";
            } else if (solvedAny > 0) {
                status = "in_progress";
            } else {
                status = "not_started";
            }

            boolean locked = false;
            String reason = null;
            int seqVal = n.getSeq() == null ? 1 : n.getSeq();
            if (isPrevDone(n.getUnlock()) && !skipped) {
                int prevSeq = seqVal - 1;
                boolean prevNotDone = false;
                if (prevSeq >= 1) {
                    Boolean prevDone = completedBySeq.get(prevSeq);
                    if (prevDone == null || !prevDone) {
                        prevNotDone = true;
                    }
                }
                // 放行上限：seq ≤ releaseLimit 的节点即使 prev 未完成也不锁
                if (prevNotDone && seqVal > releaseLimit) {
                    locked = true;
                    reason = "需先完成第 " + prevSeq + " 次课";
                }
            }

            NodeState st = new NodeState();
            st.nodeId = n.getId();
            st.seq = n.getSeq();
            st.title = n.getTitle();
            st.completed = completed;
            st.status = status;
            st.locked = locked;
            st.lockReason = reason;
            st.requiredCount = required.size();
            st.solvedRequired = solvedReq;
            p.nodes.put(n.getId(), st);
            if (n.getSeq() != null) {
                completedBySeq.put(n.getSeq(), completed);
                if (completed) {
                    p.completedLessons++;
                }
            }
        }
        p.totalLessons = ordered.size();
        p.currentSeq = firstIncompleteSeq(ordered, completedBySeq);
        return p;
    }

    private int firstIncompleteSeq(List<TrainNode> ordered, Map<Integer, Boolean> completedBySeq) {
        int current = 1;
        for (TrainNode n : ordered) {
            int seq = n.getSeq() == null ? current : n.getSeq();
            if (!Boolean.TRUE.equals(completedBySeq.get(seq))) {
                return seq;
            }
            current = seq + 1;
        }
        if (ordered.isEmpty()) {
            return 1;
        }
        Integer last = ordered.get(ordered.size() - 1).getSeq();
        return last == null ? ordered.size() + 1 : last + 1;
    }

    // ------------------------------------------------------------------
    // 访问 / 开始做题
    // ------------------------------------------------------------------

    /** 节点解锁状态（学生视角；教师/管理员恒解锁）。 */
    public TrainNodeAccessVO access(Long nodeId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainNode node = requireNode(nodeId);
        TrainPlan plan = requirePlan(node.getPlanId());
        TrainNodeAccessVO vo = new TrainNodeAccessVO();
        vo.setNodeId(node.getId());
        vo.setPlanId(plan.getId());
        vo.setSeq(node.getSeq());
        if (isStaff(cu)) {
            vo.setLocked(false);
            vo.setReason(null);
            vo.setStatus(null);
            vo.setCompleted(null);
            return vo;
        }
        requireVisible(plan, cu);
        NodeState st = compute(plan, cu.id()).nodes.get(nodeId);
        vo.setLocked(st != null && st.locked);
        vo.setReason(st == null ? null : st.lockReason);
        vo.setStatus(st == null ? null : st.status);
        vo.setCompleted(st == null ? null : st.completed);
        return vo;
    }

    /** 开始做题（服务端解锁拦截）；通过则返回本次课题目。 */
    public TrainNodeStartVO start(Long nodeId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainNode node = requireNode(nodeId);
        TrainPlan plan = requirePlan(node.getPlanId());
        TrainNodeStartVO vo = new TrainNodeStartVO();
        vo.setNodeId(node.getId());
        vo.setPlanId(plan.getId());
        vo.setSeq(node.getSeq());
        vo.setTitle(node.getTitle());

        if (!isStaff(cu)) {
            requireVisible(plan, cu);
            NodeState st = compute(plan, cu.id()).nodes.get(nodeId);
            if (st != null && st.locked) {
                throw new AccessDeniedException("该课次尚未解锁：" + st.lockReason);
            }
            vo.setUnlocked(true);
            vo.setProblems(problemVOs(overrideService.merge(plan, cu.id()).problems
                    .getOrDefault(nodeId, List.of()), acIds(cu.id())));
            vo.setMessage("已解锁，可以开始做题");
            return vo;
        }
        vo.setUnlocked(true);
        vo.setProblems(problemVOs(overrideService.merge(plan, null).problems
                .getOrDefault(nodeId, List.of()), Set.of()));
        vo.setMessage("教师/管理员不受解锁限制");
        return vo;
    }

    private List<TrainNodeProblemVO> problemVOs(List<TrainNodeProblem> nps, Set<Long> acIds) {
        List<Long> pids = new ArrayList<>();
        for (TrainNodeProblem np : nps) {
            pids.add(np.getProblemId());
        }
        Map<Long, List<String>> tags = selectionService.tagNamesOf(pids);
        List<TrainNodeProblemVO> out = new ArrayList<>();
        for (TrainNodeProblem np : nps) {
            TrainNodeProblemVO pv = new TrainNodeProblemVO();
            pv.setId(np.getId());
            pv.setProblemId(np.getProblemId());
            pv.setRequired(np.getRequired());
            pv.setTarget(np.getTarget());
            pv.setSortOrder(np.getSortOrder());
            Problem p = selectionService.getProblem(np.getProblemId());
            if (p != null) {
                pv.setPid(p.getPid());
                pv.setTitle(p.getTitle());
                pv.setDifficulty(p.getDifficulty());
            }
            pv.setTags(tags.getOrDefault(np.getProblemId(), List.of()));
            pv.setSolved(acIds.contains(np.getProblemId()));
            out.add(pv);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 成员可见性
    // ------------------------------------------------------------------

    /** 该用户是否为计划可见对象（学生范围=本人；班级范围=班内成员）。 */
    public boolean isPlanMember(TrainPlan plan, Long userId) {
        if (plan == null || userId == null) {
            return false;
        }
        if ("student".equals(plan.getScope())) {
            return userId.equals(plan.getStudentId());
        }
        if ("class".equals(plan.getScope()) && plan.getClazzId() != null) {
            if (clazzService.isMember(plan.getClazzId(), userId)) {
                return true;
            }
        }
        // 手动分配的学生
        Long count = planStudentMapper.selectCount(
                new LambdaQueryWrapper<TrainPlanStudent>()
                        .eq(TrainPlanStudent::getPlanId, plan.getId())
                        .eq(TrainPlanStudent::getStudentId, userId));
        return count != null && count > 0;
    }

    /** 校验学生可见该计划，否则 403。 */
    public void requireVisible(TrainPlan plan, CurrentUser cu) {
        if (cu == null) {
            throw new AccessDeniedException("未登录");
        }
        if (isPlanMember(plan, cu.id())) {
            return;
        }
        throw new AccessDeniedException("无权访问该训练计划");
    }

    /** 教师/管理员（含员工视角）不受解锁限制。 */
    public boolean isStaff(CurrentUser cu) {
        return PermissionService.hasAny(cu, PermKeys.TRAIN_MANAGE, PermKeys.TRAIN_VIEW_STAFF);
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    public List<TrainNode> nodesOf(Long planId) {
        return nodeMapper.selectList(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, planId)
                .orderByAsc(TrainNode::getSeq).orderByAsc(TrainNode::getId));
    }

    public Map<Long, List<TrainNodeProblem>> problemsOfNodes(List<Long> nodeIds) {
        Map<Long, List<TrainNodeProblem>> map = new LinkedHashMap<>();
        if (nodeIds == null || nodeIds.isEmpty()) {
            return map;
        }
        for (TrainNodeProblem np : nodeProblemMapper.selectList(new LambdaQueryWrapper<TrainNodeProblem>()
                .in(TrainNodeProblem::getNodeId, nodeIds)
                .orderByAsc(TrainNodeProblem::getSortOrder).orderByAsc(TrainNodeProblem::getId))) {
            map.computeIfAbsent(np.getNodeId(), k -> new ArrayList<>()).add(np);
        }
        return map;
    }

    public Set<Long> acProblemIds(Long studentId) {
        if (studentId == null) {
            return Set.of();
        }
        return new LinkedHashSet<>(queryMapper.selectAcProblemIds(studentId));
    }

    private Set<Long> acIds(Long studentId) {
        return studentId == null ? Set.of() : new LinkedHashSet<>(acProblemIds(studentId));
    }

    private TrainNode requireNode(Long nodeId) {
        if (nodeId == null) {
            throw new com.ojtime.web.common.ResourceNotFoundException("节点不存在: id=null");
        }
        if (nodeId > 0) {
            TrainNode n = nodeMapper.selectById(nodeId);
            if (n == null) {
                throw new com.ojtime.web.common.ResourceNotFoundException("节点不存在: id=" + nodeId);
            }
            return n;
        }
        // 负数 id = 学生个人覆盖新增课次（合成节点）
        TrainStudentOverride ov = overrideService.overrideRow(-nodeId);
        if (ov == null) {
            throw new com.ojtime.web.common.ResourceNotFoundException("节点不存在: id=" + nodeId);
        }
        TrainNode n = new TrainNode();
        n.setId(nodeId);
        n.setPlanId(ov.getPlanId());
        n.setSeq(ov.getSeq());
        n.setTitle(ov.getTitle());
        n.setTarget(ov.getTarget());
        n.setUnlock(ov.getUnlock());
        n.setStatus("draft");
        return n;
    }

    private TrainPlan requirePlan(Long planId) {
        TrainPlan p = planId == null ? null : planMapper.selectById(planId);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new com.ojtime.web.common.ResourceNotFoundException("训练计划不存在: id=" + planId);
        }
        return p;
    }

    // ==================================================================
    // 学情分析（教师端：学生 × 课次 × 题目的完成情况 + 提交明细）
    // ==================================================================

    /**
     * 学情分析：聚合某训练计划下所有学生的逐课次逐题目完成情况与提交记录。
     * 仅教师/管理员可调用。
     */
    public com.ojtime.web.train.dto.TrainLearningProgressVO learningProgress(Long planId) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE,
                "仅教师或管理员可查看看学情分析");
        TrainPlan plan = requirePlan(planId);

        com.ojtime.web.train.dto.TrainLearningProgressVO vo =
                new com.ojtime.web.train.dto.TrainLearningProgressVO();
        vo.setPlanId(plan.getId());
        vo.setPlanTitle(plan.getTitle());

        // 节点列表（班级基础节点，不含学生覆盖）
        List<TrainNode> nodes = nodesOf(planId);
        Map<Long, List<TrainNodeProblem>> nodeProblems = problemsOfNodes(ids(nodes));

        // 课次信息
        List<com.ojtime.web.train.dto.TrainLearningProgressVO.LessonInfo> lessons = new ArrayList<>();
        for (TrainNode n : nodes) {
            com.ojtime.web.train.dto.TrainLearningProgressVO.LessonInfo li =
                    new com.ojtime.web.train.dto.TrainLearningProgressVO.LessonInfo();
            li.setNodeId(n.getId());
            li.setSeq(n.getSeq());
            li.setTitle(n.getTitle());
            li.setProblemCount(nodeProblems.getOrDefault(n.getId(), List.of()).size());
            lessons.add(li);
        }
        vo.setLessons(lessons);

        // 学生列表
        List<Long> studentIds = new ArrayList<>();
        if ("student".equals(plan.getScope()) && plan.getStudentId() != null) {
            studentIds.add(plan.getStudentId());
        } else if ("class".equals(plan.getScope()) && plan.getClazzId() != null) {
            studentIds.addAll(clazzService.studentUserIds(plan.getClazzId()));
        }

        Map<Long, String> usernameMap = new HashMap<>();
        Map<Long, String> realnameMap = new HashMap<>();
        for (Long sid : studentIds) {
            var u = userOf(sid);
            if (u != null) {
                usernameMap.put(sid, u.getUsername());
                realnameMap.put(sid, u.getRealname());
            }
            com.ojtime.web.train.dto.TrainLearningProgressVO.StudentInfo si =
                    new com.ojtime.web.train.dto.TrainLearningProgressVO.StudentInfo();
            si.setStudentId(sid);
            si.setUsername(usernameMap.get(sid));
            si.setRealname(realnameMap.get(sid));
            vo.getStudents().add(si);
        }

        // 逐学生计算
        for (Long sid : studentIds) {
            Progress pr = compute(plan, sid);

            // 收集该生计划内所有题目 id
            Set<Long> allProblemIds = new LinkedHashSet<>();
            for (TrainNode n : nodes) {
                for (TrainNodeProblem np : nodeProblems.getOrDefault(n.getId(), List.of())) {
                    allProblemIds.add(np.getProblemId());
                }
            }

            // 该生的逐题统计 + 提交明细
            Map<Long, com.ojtime.web.train.mapper.TrainQueryMapper.ProblemStatRow> statMap = new HashMap<>();
            if (!allProblemIds.isEmpty()) {
                List<com.ojtime.web.train.mapper.TrainQueryMapper.ProblemStatRow> stats =
                        queryMapper.selectProblemStats(sid, new ArrayList<>(allProblemIds));
                for (var s : stats) {
                    statMap.put(s.getProblemId(), s);
                }
            }

            Map<Long, List<com.ojtime.web.train.mapper.TrainQueryMapper.SubmissionRow>> submByProblem = new HashMap<>();
            if (!allProblemIds.isEmpty()) {
                List<com.ojtime.web.train.mapper.TrainQueryMapper.SubmissionRow> subms =
                        queryMapper.selectSubmissions(sid, new ArrayList<>(allProblemIds));
                for (var s : subms) {
                    submByProblem.computeIfAbsent(s.getProblemId(), k -> new ArrayList<>()).add(s);
                }
            }

            // 逐课次生成行
            for (TrainNode n : nodes) {
                List<TrainNodeProblem> problems = nodeProblems.getOrDefault(n.getId(), List.of());
                NodeState ns = pr.nodes.get(n.getId());

                com.ojtime.web.train.dto.TrainLearningProgressVO.StudentLessonProgress row =
                        new com.ojtime.web.train.dto.TrainLearningProgressVO.StudentLessonProgress();
                row.setStudentId(sid);
                row.setNodeId(n.getId());
                row.setStatus(ns == null ? "not_started" : ns.status);
                row.setTotalCount(problems.size());
                row.setSolvedCount(ns == null ? 0 : ns.solvedRequired);

                // 逐题
                for (TrainNodeProblem np : problems) {
                    com.ojtime.web.train.dto.TrainLearningProgressVO.ProblemProgress pp =
                            new com.ojtime.web.train.dto.TrainLearningProgressVO.ProblemProgress();
                    pp.setProblemId(np.getProblemId());
                    pp.setRequired(np.getRequired() == null || Boolean.TRUE.equals(np.getRequired()));

                    Problem p = selectionService.getProblem(np.getProblemId());
                    if (p != null) {
                        pp.setPid(p.getPid());
                        pp.setTitle(p.getTitle());
                        pp.setDifficulty(p.getDifficulty());
                    }

                    var stat = statMap.get(np.getProblemId());
                    if (stat != null) {
                        pp.setSolved(Boolean.TRUE.equals(stat.getSolved()));
                        pp.setAttempts(stat.getAttempts() == null ? 0 : stat.getAttempts());
                        pp.setBestStatus(stat.getBestStatus());
                        pp.setAcTimeMs(stat.getAcTimeMs());
                        pp.setLastSubmitAt(stat.getLastSubmitAt());
                    } else {
                        pp.setSolved(false);
                        pp.setAttempts(0);
                        pp.setBestStatus(null);
                    }

                    // 提交明细
                    var subms = submByProblem.getOrDefault(np.getProblemId(), List.of());
                    for (var s : subms) {
                        com.ojtime.web.train.dto.TrainLearningProgressVO.SubmissionInfo si =
                                new com.ojtime.web.train.dto.TrainLearningProgressVO.SubmissionInfo();
                        si.setRecordId(s.getId());
                        si.setStatus(s.getStatus());
                        si.setScore(s.getScore());
                        si.setTimeMs(s.getTimeMs());
                        si.setMemoryKb(s.getMemoryKb());
                        si.setLanguage(s.getLanguage());
                        si.setCreatedAt(s.getCreatedAt());
                        pp.getSubmissions().add(si);
                    }

                    row.getProblems().add(pp);
                }

                vo.getRows().add(row);
            }
        }

        return vo;
    }

    private com.ojtime.web.record.entity.User userOf(Long userId) {
        if (userId == null) return null;
        return userMapper.selectById(userId);
    }

    public static String normalizeUnlock(String unlock) {
        if (unlock == null || unlock.isBlank()) {
            return UNLOCK_PREV_DONE;
        }
        String s = unlock.trim().toUpperCase();
        return switch (s) {
            case "NONE", "OFF", "FREE" -> UNLOCK_NONE;
            case "PREV_NODE_DONE", "AFTER_PREV", "AFTER_PREV_DONE", "PREV", "PREV_DONE" -> UNLOCK_PREV_DONE;
            default -> s;
        };
    }

    public static boolean isPrevDone(String unlock) {
        return UNLOCK_PREV_DONE.equals(normalizeUnlock(unlock));
    }

    // ==================================================================
    // 班级进度看板（功能3）
    // ==================================================================

    /**
     * 班级进度看板：按训练计划 + 班级维度，返回每个学生的进度概览。
     *
     * @param planId 计划 id
     * @param sortBy 排序字段：progress（进度）/ activity（活跃度）/ name（姓名）
     * @return 班级进度 VO
     */
    public com.ojtime.web.train.dto.TrainClassProgressVO classProgressBoard(Long planId, String sortBy) {
        CurrentUser cu = PermissionService.require(PermKeys.TRAIN_MANAGE,
                "仅教师或管理员可查看班级进度看板");
        TrainPlan plan = requirePlan(planId);

        var out = new com.ojtime.web.train.dto.TrainClassProgressVO();
        out.setPlanId(plan.getId());
        out.setPlanTitle(plan.getTitle());
        out.setClazzId(plan.getClazzId());
        if (plan.getClazzId() != null) {
            var c = clazzOf(plan.getClazzId());
            if (c != null) out.setClazzName(c.getName());
        }

        // 节点和题目信息
        List<TrainNode> nodes = nodesOf(planId);
        Map<Long, List<TrainNodeProblem>> nodeProblems = problemsOfNodes(ids(nodes));
        int totalProblems = 0;
        for (var list : nodeProblems.values()) totalProblems += list.size();
        out.setTotalLessons(nodes.size());
        out.setTotalProblems(totalProblems);

        // 收集所有学生 id
        List<Long> studentIds = new ArrayList<>();
        Set<Long> seen = new java.util.HashSet<>();
        if ("class".equals(plan.getScope()) && plan.getClazzId() != null) {
            for (Long uid : clazzService.studentUserIds(plan.getClazzId())) {
                if (uid != null && seen.add(uid)) studentIds.add(uid);
            }
        }
        if ("student".equals(plan.getScope()) && plan.getStudentId() != null) {
            if (seen.add(plan.getStudentId())) studentIds.add(plan.getStudentId());
        }
        // 手动分配
        var manual = planStudentMapper.selectList(
                new LambdaQueryWrapper<TrainPlanStudent>().eq(TrainPlanStudent::getPlanId, planId));
        for (var ps : manual) {
            if (ps.getStudentId() != null && seen.add(ps.getStudentId()))
                studentIds.add(ps.getStudentId());
        }

        out.setTotalStudents(studentIds.size());

        // 逐学生计算
        double totalProgress = 0;
        int completedCount = 0;
        int activeCount = 0;
        int overdueStudentCount = 0;
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now();

        for (Long sid : studentIds) {
            var row = new com.ojtime.web.train.dto.TrainClassProgressVO.StudentProgressRow();
            row.setStudentId(sid);
            var u = userMapper.selectById(sid);
            if (u != null) {
                row.setUsername(u.getUsername());
                row.setRealname(u.getRealname());
            }

            Progress pr = compute(plan, sid);
            row.setTotalLessons(pr.totalLessons);
            row.setCompletedLessons(pr.completedLessons);
            row.setCurrentSeq(pr.currentSeq);

            // 当前课次标题
            if (pr.currentSeq > 0 && pr.currentSeq <= nodes.size()) {
                // 找到当前 seq 对应的节点标题
                for (TrainNode n : nodes) {
                    if (n.getSeq() != null && n.getSeq() == pr.currentSeq) {
                        row.setCurrentLessonTitle(n.getTitle());
                        break;
                    }
                }
            } else if (pr.currentSeq > nodes.size() && !nodes.isEmpty()) {
                row.setCurrentLessonTitle("已全部完成");
            }

            // AC 题数
            Set<Long> allProblemIds = new LinkedHashSet<>();
            for (TrainNode n : nodes) {
                for (TrainNodeProblem np : nodeProblems.getOrDefault(n.getId(), List.of())) {
                    allProblemIds.add(np.getProblemId());
                }
            }
            int acCount = 0;
            if (!allProblemIds.isEmpty()) {
                var acIds = queryMapper.selectAcProblemIdsIn(sid, new ArrayList<>(allProblemIds));
                acCount = acIds == null ? 0 : acIds.size();
            }
            row.setAcProblems(acCount);
            row.setTotalProblems(totalProblems);

            // 进度百分比
            double progress = totalProblems > 0 ? (acCount * 100.0 / totalProblems) : 0;
            row.setProgress(Math.round(progress * 10.0) / 10.0);
            totalProgress += progress;

            if (pr.completedLessons >= pr.totalLessons && pr.totalLessons > 0) {
                completedCount++;
            }

            // 最近活跃时间 & 停滞天数
            var lastActive = lastActiveTime(sid, allProblemIds);
            row.setLastActiveAt(lastActive);
            int stuckDays = 0;
            if (lastActive != null) {
                long days = java.time.Duration.between(lastActive, now).toDays();
                stuckDays = (int) days;
            }
            row.setStuckDays(stuckDays);

            // 活跃判断：近7天有提交
            if (lastActive != null && java.time.Duration.between(lastActive, now).toDays() < 7) {
                activeCount++;
            }

            // 状态标签
            String status = "normal";
            double expectedProgress = computeExpectedProgress(plan, nodes.size());

            // 逾期判断：当前课次未完成 且 当前时间 > 截止日期
            boolean overdue = false;
            OffsetDateTime currentDeadline = null;
            if (pr.currentSeq > 0 && pr.completedLessons < pr.totalLessons) {
                for (TrainNode n : nodes) {
                    if (n.getSeq() != null && n.getSeq() == pr.currentSeq && n.getDeadline() != null) {
                        currentDeadline = n.getDeadline();
                        if (now.isAfter(n.getDeadline())) {
                            overdue = true;
                        }
                        break;
                    }
                }
            }
            row.setOverdue(overdue);
            row.setCurrentDeadline(currentDeadline);

            if (overdue) {
                status = "overdue";
            } else if (stuckDays >= 3 && pr.completedLessons < pr.totalLessons) {
                status = "stagnant";
            } else if (progress > expectedProgress + 15) {
                status = "ahead";
            } else if (progress < expectedProgress - 15) {
                status = "behind";
            }
            row.setStatus(status);

            out.getStudents().add(row);
            if (overdue) overdueStudentCount++;
        }

        out.setAvgProgress(studentIds.isEmpty() ? 0.0 :
                Math.round(totalProgress / studentIds.size() * 10.0) / 10.0);
        out.setCompletionRate(studentIds.isEmpty() ? 0.0 :
                Math.round(completedCount * 1000.0 / studentIds.size()) / 10.0);
        out.setActiveCount(activeCount);
        out.setOverdueCount(overdueStudentCount);

        // 排序
        String sort = sortBy == null ? "progress" : sortBy;
        out.getStudents().sort((a, b) -> switch (sort) {
            case "activity" -> {
                var ta = a.getLastActiveAt();
                var tb = b.getLastActiveAt();
                if (ta == null && tb == null) yield 0;
                if (ta == null) yield 1;
                if (tb == null) yield -1;
                yield tb.compareTo(ta); // 最近的在前
            }
            case "name" -> {
                String na = a.getRealname() != null ? a.getRealname() : a.getUsername();
                String nb = b.getRealname() != null ? b.getRealname() : b.getUsername();
                if (na == null) na = "";
                if (nb == null) nb = "";
                yield na.compareTo(nb);
            }
            default -> Double.compare(b.getProgress() != null ? b.getProgress() : 0,
                    a.getProgress() != null ? a.getProgress() : 0); // 进度高的在前
        });

        return out;
    }

    /** 最近一次在计划相关题目上的提交时间。 */
    private java.time.OffsetDateTime lastActiveTime(Long studentId, Set<Long> problemIds) {
        if (problemIds == null || problemIds.isEmpty()) return null;
        var subms = queryMapper.selectSubmissions(studentId, new ArrayList<>(problemIds));
        if (subms == null || subms.isEmpty()) return null;
        java.time.OffsetDateTime latest = null;
        for (var s : subms) {
            if (latest == null || s.getCreatedAt().isAfter(latest)) {
                latest = s.getCreatedAt();
            }
        }
        return latest;
    }

    /** 估算期望进度百分比（根据计划生效时间推算）。简单版：按生效时间线性到 100%。 */
    private double computeExpectedProgress(TrainPlan plan, int totalLessons) {
        if (plan.getActivatedAt() == null || totalLessons <= 0) return 50.0;
        // 假设每周 2 次课，每次 1 课次，大约需要 totalLessons * 3.5 天完成全部
        long daysSinceActive = java.time.Duration.between(plan.getActivatedAt(),
                java.time.OffsetDateTime.now()).toDays();
        double totalExpectedDays = totalLessons * 3.5;
        if (totalExpectedDays <= 0) return 50.0;
        double expected = (daysSinceActive / totalExpectedDays) * 100;
        return Math.max(0, Math.min(100, expected));
    }

    private Clazz clazzOf(Long clazzId) {
        if (clazzId == null) return null;
        return clazzMapper.selectById(clazzId);
    }

    // ==================================================================
    // 学生详细进度统计（功能4）
    // ==================================================================

    /**
     * 学生训练详细进度：每题的提交次数、首次AC用时、错误次数、知识点等。
     */
    public com.ojtime.web.train.dto.TrainStudentDetailProgressVO studentDetailProgress(
            Long planId, Long studentId) {
        CurrentUser cu = AuthUtils.requireUser();
        TrainPlan plan = requirePlan(planId);
        // 教师/管理员 或 学生本人可看
        boolean isStaff = PermissionService.hasAny(cu, PermKeys.TRAIN_MANAGE, PermKeys.TRAIN_VIEW_STAFF);
        if (!isStaff && !cu.id().equals(studentId)) {
            throw new org.springframework.security.access.AccessDeniedException("无权查看");
        }
        if (!isStaff) {
            requireVisible(plan, cu);
        }

        var out = new com.ojtime.web.train.dto.TrainStudentDetailProgressVO();
        out.setPlanId(plan.getId());
        out.setPlanTitle(plan.getTitle());
        out.setStudentId(studentId);
        var u = userMapper.selectById(studentId);
        if (u != null) {
            out.setUsername(u.getUsername());
            out.setRealname(u.getRealname());
        }

        // 节点和题目
        List<TrainNode> nodes = nodesOf(planId);
        Map<Long, List<TrainNodeProblem>> nodeProblems = problemsOfNodes(ids(nodes));

        // 收集所有题目 id
        List<Long> allProblemIds = new ArrayList<>();
        Map<Long, TrainNodeProblem> npMap = new HashMap<>();
        for (var n : nodes) {
            for (var np : nodeProblems.getOrDefault(n.getId(), List.of())) {
                allProblemIds.add(np.getProblemId());
                npMap.put(np.getProblemId(), np);
            }
        }

        // 获取每题统计
        Map<Long, com.ojtime.web.train.mapper.TrainQueryMapper.ProblemStatRow> statMap = new HashMap<>();
        if (!allProblemIds.isEmpty()) {
            var stats = queryMapper.selectProblemStats(studentId, allProblemIds);
            for (var s : stats) statMap.put(s.getProblemId(), s);
        }

        // 获取所有提交记录（用于计算首次AC用时）
        Map<Long, List<com.ojtime.web.train.mapper.TrainQueryMapper.SubmissionRow>> submByProblem = new HashMap<>();
        if (!allProblemIds.isEmpty()) {
            var subms = queryMapper.selectSubmissions(studentId, allProblemIds);
            for (var s : subms) {
                submByProblem.computeIfAbsent(s.getProblemId(), k -> new ArrayList<>()).add(s);
            }
        }

        // 题目信息
        Map<Long, Problem> problemMap = new HashMap<>();
        if (!allProblemIds.isEmpty()) {
            for (Long pid : allProblemIds) {
                Problem p = selectionService.getProblem(pid);
                if (p != null) problemMap.put(pid, p);
            }
        }

        // 题目标签
        Map<Long, List<String>> tagMap = selectionService.tagNamesOf(allProblemIds);

        // 全局统计
        int totalSubmissions = 0;
        int solvedCount = 0;
        int totalTimeMinutes = 0;
        Set<String> allTags = new java.util.HashSet<>();
        Set<String> masteredTags = new java.util.HashSet<>();

        // 逐课次、逐题组织
        for (TrainNode n : nodes) {
            var lesson = new com.ojtime.web.train.dto.TrainStudentDetailProgressVO.LessonDetail();
            lesson.setNodeId(n.getId());
            lesson.setSeq(n.getSeq());
            lesson.setTitle(n.getTitle());

            Progress p = compute(plan, studentId);
            NodeState ns = p.nodes.get(n.getId());
            lesson.setStatus(ns == null ? "not_started" : ns.status);

            for (var np : nodeProblems.getOrDefault(n.getId(), List.of())) {
                var pd = new com.ojtime.web.train.dto.TrainStudentDetailProgressVO.ProblemDetail();
                pd.setProblemId(np.getProblemId());
                pd.setRequired(np.getRequired());

                Problem prob = problemMap.get(np.getProblemId());
                if (prob != null) {
                    pd.setPid(prob.getPid());
                    pd.setTitle(prob.getTitle());
                    pd.setDifficulty(prob.getDifficulty());
                }

                var stat = statMap.get(np.getProblemId());
                int attempts = stat == null ? 0 : (stat.getAttempts() == null ? 0 : stat.getAttempts());
                boolean solved = stat != null && Boolean.TRUE.equals(stat.getSolved());
                pd.setSubmissionCount(attempts);
                pd.setSolved(solved);
                pd.setWrongCount(Math.max(0, attempts - (solved ? 1 : 0)));

                totalSubmissions += attempts;
                if (solved) solvedCount++;

                // 首次 AC 用时
                var subms = submByProblem.get(np.getProblemId());
                if (subms != null && !subms.isEmpty()) {
                    // 按时间升序
                    var sorted = new ArrayList<>(subms);
                    sorted.sort((a, b) -> a.getCreatedAt().compareTo(b.getCreatedAt()));
                    pd.setFirstSubmitAt(sorted.get(0).getCreatedAt());
                    pd.setLastSubmitAt(sorted.get(sorted.size() - 1).getCreatedAt());

                    // 找首次 AC
                    for (var s : sorted) {
                        if ("AC".equals(s.getStatus())) {
                            long minutes = java.time.Duration.between(
                                    sorted.get(0).getCreatedAt(), s.getCreatedAt()).toMinutes();
                            pd.setFirstAcTimeMinutes((int) minutes);
                            totalTimeMinutes += minutes;
                            break;
                        }
                    }
                }

                // 标签
                var tags = tagMap.getOrDefault(np.getProblemId(), List.of());
                pd.setTags(new ArrayList<>(tags));
                allTags.addAll(tags);
                if (solved) masteredTags.addAll(tags);

                lesson.getProblems().add(pd);
            }

            out.getLessons().add(lesson);
        }

        out.setTotalSubmissions(totalSubmissions);
        out.setCorrectRate(allProblemIds.isEmpty() ? 0.0 :
                Math.round(solvedCount * 1000.0 / allProblemIds.size()) / 10.0);
        out.setAcRate(totalSubmissions > 0 ?
                Math.round(solvedCount * 1000.0 / totalSubmissions) / 10.0 : 0.0);
        out.setTotalTimeMinutes(totalTimeMinutes);
        out.setAvgTimePerProblem(solvedCount > 0 ?
                Math.round(totalTimeMinutes * 10.0 / solvedCount) / 10.0 : 0.0);
        out.setMasteredTags(masteredTags.size());
        out.setTotalTags(allTags.size());

        return out;
    }

    private static List<Long> ids(List<TrainNode> nodes) {
        List<Long> ids = new ArrayList<>();
        for (TrainNode n : nodes) {
            ids.add(n.getId());
        }
        return ids;
    }

    /** 计划某学生进度汇总。 */
    public static class Progress {
        public final Map<Long, NodeState> nodes = new LinkedHashMap<>();
        public int totalLessons;
        public int completedLessons;
        /** 当前课次（第一个未完成课次的 seq；全部完成为 totalLessons+1）。 */
        public int currentSeq = 1;
    }

    /** 单节点状态。 */
    public static class NodeState {
        public Long nodeId;
        public Integer seq;
        public String title;
        public boolean completed;
        public String status;
        public boolean locked;
        public String lockReason;
        public int requiredCount;
        public int solvedRequired;
    }
}
