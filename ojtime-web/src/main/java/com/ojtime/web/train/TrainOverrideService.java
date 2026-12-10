package com.ojtime.web.train;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.train.dto.TrainDirectionDTO;
import com.ojtime.web.train.dto.TrainStudentOverrideRequest;
import com.ojtime.web.train.entity.TrainDirection;
import com.ojtime.web.train.entity.TrainNode;
import com.ojtime.web.train.entity.TrainNodeProblem;
import com.ojtime.web.train.entity.TrainPlan;
import com.ojtime.web.train.entity.TrainStudentDir;
import com.ojtime.web.train.entity.TrainStudentOverride;
import com.ojtime.web.train.mapper.TrainDirectionMapper;
import com.ojtime.web.train.mapper.TrainNodeMapper;
import com.ojtime.web.train.mapper.TrainNodeProblemMapper;
import com.ojtime.web.train.mapper.TrainStudentDirMapper;
import com.ojtime.web.train.mapper.TrainStudentOverrideMapper;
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
 * 班级面板（P4）：计划内「每学生覆盖」的读写与「班级基础 ⊕ 个人覆盖」合并。
 *
 * <p>粒度：
 * <ul>
 *   <li>{@code train_student_override}：按 (plan, student, seq) 覆盖该生的某次课（或 removed 表示删掉）；</li>
 *   <li>{@code train_student_dir}：该生方向覆盖（可空 = 继承班级方向）。</li>
 * </ul>
 * 学生有效方案 = 班级基础（train_node / train_node_problem）按 seq 合并个人覆盖。
 * 无覆盖的学生 = 纯继承，随班级基础变更而变；有覆盖的学生不随班级变更（个人覆盖优先）。</p>
 *
 * <p>合成节点 id：继承/被覆盖的基础节点沿用<b>基础节点真 id</b>；
 * 该生新增的课次用<b>负数</b>合成 id（{@code -覆盖行id}），与正的基础节点 id 不冲突。</p>
 */
@Service
public class TrainOverrideService {

    private final TrainNodeMapper nodeMapper;
    private final TrainNodeProblemMapper nodeProblemMapper;
    private final TrainStudentOverrideMapper overrideMapper;
    private final TrainStudentDirMapper dirMapper;
    private final TrainDirectionMapper directionMapper;
    private final ObjectMapper objectMapper;

    public TrainOverrideService(TrainNodeMapper nodeMapper,
                                TrainNodeProblemMapper nodeProblemMapper,
                                TrainStudentOverrideMapper overrideMapper,
                                TrainStudentDirMapper dirMapper,
                                TrainDirectionMapper directionMapper,
                                ObjectMapper objectMapper) {
        this.nodeMapper = nodeMapper;
        this.nodeProblemMapper = nodeProblemMapper;
        this.overrideMapper = overrideMapper;
        this.dirMapper = dirMapper;
        this.directionMapper = directionMapper;
        this.objectMapper = objectMapper;
    }

    // ==================================================================
    // 查询
    // ==================================================================

    public List<TrainStudentOverride> rowsOf(Long planId, Long studentId) {        if (planId == null || studentId == null) {
            return List.of();
        }
        return overrideMapper.selectList(new LambdaQueryWrapper<TrainStudentOverride>()
                .eq(TrainStudentOverride::getPlanId, planId)
                .eq(TrainStudentOverride::getStudentId, studentId)
                .orderByAsc(TrainStudentOverride::getSeq));
    }

    public TrainStudentDir dirOf(Long planId, Long studentId) {
        if (planId == null || studentId == null) {
            return null;
        }
        return dirMapper.selectOne(new LambdaQueryWrapper<TrainStudentDir>()
                .eq(TrainStudentDir::getPlanId, planId)
                .eq(TrainStudentDir::getStudentId, studentId)
                .last("LIMIT 1"));
    }

    /** 按覆盖行 id 取行（负合成节点 id 的解析）。 */
    public TrainStudentOverride overrideRow(Long rowId) {
        return rowId == null ? null : overrideMapper.selectById(rowId);
    }

    /** 该生是否已单独调整（有节点覆盖 或 方向覆盖）。 */
    public boolean isOverridden(Long planId, Long studentId) {
        if (!rowsOf(planId, studentId).isEmpty()) {
            return true;
        }
        return dirOf(planId, studentId) != null;
    }

    /** 该计划下「已单独调整」的学生 id 集合。 */
    public Set<Long> overriddenStudents(Long planId) {
        Set<Long> out = new LinkedHashSet<>();
        if (planId == null) {
            return out;
        }
        for (TrainStudentOverride r : overrideMapper.selectList(new LambdaQueryWrapper<TrainStudentOverride>()
                .eq(TrainStudentOverride::getPlanId, planId))) {
            if (r.getStudentId() != null) {
                out.add(r.getStudentId());
            }
        }
        for (TrainStudentDir d : dirMapper.selectList(new LambdaQueryWrapper<TrainStudentDir>()
                .eq(TrainStudentDir::getPlanId, planId))) {
            if (d.getStudentId() != null) {
                out.add(d.getStudentId());
            }
        }
        return out;
    }

    /** 覆盖课次数（含新增/修改/删除），用于面板展示。 */
    public int overrideCount(Long planId, Long studentId) {
        int n = rowsOf(planId, studentId).size();
        if (dirOf(planId, studentId) != null) {
            n += 1;
        }
        return n;
    }

    // ==================================================================
    // 合并：班级基础 ⊕ 个人覆盖 → 该生有效方案
    // ==================================================================

    /**
     * 合并出某学生的有效节点与题目。
     *
     * @param plan      计划（仅 scope=class 会应用覆盖）
     * @param studentId 学生；null = 只看班级基础（教师视角）
     */
    public MergedPlan merge(TrainPlan plan, Long studentId) {
        List<TrainNode> base = baseNodes(plan.getId());
        Map<Long, List<TrainNodeProblem>> baseProblems = baseProblems(base);
        MergedPlan m = new MergedPlan();

        boolean applyOverride = plan != null && "class".equals(plan.getScope()) && studentId != null;
        if (!applyOverride) {
            m.nodes = base;
            m.problems = baseProblems;
            m.direction = baseDirection(plan.getId());
            return m;
        }

        TrainStudentDir sdir = dirOf(plan.getId(), studentId);
        m.direction = sdir != null ? toDTO(sdir) : baseDirection(plan.getId());

        List<TrainStudentOverride> rows = rowsOf(plan.getId(), studentId);
        if (rows.isEmpty()) {
            m.nodes = base;
            m.problems = baseProblems;
            return m;
        }
        m.overridden = true;

        Map<Integer, TrainStudentOverride> bySeq = new LinkedHashMap<>();
        for (TrainStudentOverride r : rows) {
            if (r.getSeq() != null) {
                bySeq.put(r.getSeq(), r);
            }
        }
        Set<Integer> baseSeqs = new LinkedHashSet<>();
        List<TrainNode> out = new ArrayList<>();
        Map<Long, List<TrainNodeProblem>> outProbs = new LinkedHashMap<>();

        for (TrainNode bn : base) {
            baseSeqs.add(bn.getSeq());
            TrainStudentOverride ov = bySeq.get(bn.getSeq());
            if (ov == null) {
                out.add(bn);
                outProbs.put(bn.getId(), baseProblems.getOrDefault(bn.getId(), List.of()));
                continue;
            }
            if (Boolean.TRUE.equals(ov.getRemoved())) {
                continue;
            }
            TrainNode merged = synthNode(bn.getId(), plan.getId(), bn.getSeq(), ov, bn);
            out.add(merged);
            outProbs.put(bn.getId(), parseProblems(bn.getId(), ov.getProblems()));
        }
        // 该生新增课次（seq 不在班级基础里）
        for (TrainStudentOverride ov : rows) {
            if (ov.getSeq() == null || baseSeqs.contains(ov.getSeq()) || Boolean.TRUE.equals(ov.getRemoved())) {
                continue;
            }
            Long syntheticId = -ov.getId();
            out.add(synthNode(syntheticId, plan.getId(), ov.getSeq(), ov, null));
            outProbs.put(syntheticId, parseProblems(syntheticId, ov.getProblems()));
        }
        out.sort((a, b) -> {
            int sa = a.getSeq() == null ? 0 : a.getSeq();
            int sb = b.getSeq() == null ? 0 : b.getSeq();
            if (sa != sb) {
                return Integer.compare(sa, sb);
            }
            return Long.compare(a.getId(), b.getId());
        });
        m.nodes = out;
        m.problems = outProbs;
        return m;
    }

    /** 学生有效方向（个人优先，否则班级）。 */
    public TrainDirectionDTO effectiveDirection(TrainPlan plan, Long studentId) {
        if (plan != null && "class".equals(plan.getScope()) && studentId != null) {
            TrainStudentDir sd = dirOf(plan.getId(), studentId);
            if (sd != null) {
                return toDTO(sd);
            }
        }
        return baseDirection(plan == null ? null : plan.getId());
    }

    public TrainDirectionDTO baseDirection(Long planId) {
        TrainDirection d = planId == null ? null : directionMapper.selectById(planId);
        TrainDirectionDTO vo = new TrainDirectionDTO();
        if (d == null) {
            return vo;
        }
        vo.setTagIds(readTagIds(d.getTagIds()));
        vo.setDifficultyMin(d.getDifficultyMin());
        vo.setDifficultyMax(d.getDifficultyMax());
        vo.setDescription(d.getDescription());
        vo.setIntent(d.getIntent());
        return vo;
    }

    // ==================================================================
    // 保存 / 清除
    // ==================================================================

    /**
     * 保存某学生的个人覆盖：与班级基础做 diff，只落「有差异」的覆盖行（保持「继承」语义）。
     * 传入的 {@code nodes} 应是<b>该生完整有效方案</b>（按 seq）。
     */
    @Transactional
    public void save(Long planId, Long studentId, TrainStudentOverrideRequest req) {
        List<TrainNode> base = baseNodes(planId);
        Map<Integer, TrainNode> baseBySeq = new LinkedHashMap<>();
        Map<Long, List<TrainNodeProblem>> baseProblems = baseProblems(base);
        for (TrainNode n : base) {
            if (n.getSeq() != null) {
                baseBySeq.put(n.getSeq(), n);
            }
        }

        Set<Integer> incomingSeqs = new LinkedHashSet<>();
        List<TrainStudentOverride> rows = new ArrayList<>();
        List<TrainStudentOverrideRequest.NodeOverride> inNodes =
                req == null || req.getNodes() == null ? null : req.getNodes();
        if (inNodes != null) {
            for (TrainStudentOverrideRequest.NodeOverride no : inNodes) {
                if (no == null || no.getSeq() == null) {
                    continue;
                }
                incomingSeqs.add(no.getSeq());
                TrainNode bn = baseBySeq.get(no.getSeq());
                if (Boolean.TRUE.equals(no.getRemoved())) {
                    if (bn != null) {
                        rows.add(removedRow(planId, studentId, no.getSeq()));
                    }
                    continue;
                }
                if (bn == null) {
                    // 该生新增课次
                    rows.add(nodeRow(planId, studentId, no.getSeq(), no.getTitle(), no.getTarget(),
                            no.getUnlock(), writeProblems(no)));
                } else if (differs(bn, baseProblems.getOrDefault(bn.getId(), List.of()), no)) {
                    rows.add(nodeRow(planId, studentId, no.getSeq(),
                            blankToNull(no.getTitle()), blankToNull(no.getTarget()),
                            blankToNull(no.getUnlock()), writeProblems(no)));
                }
            }
            // 班级有、但该生方案里没有的课次 → 视为该生删掉了
            for (TrainNode bn : base) {
                if (bn.getSeq() != null && !incomingSeqs.contains(bn.getSeq())) {
                    rows.add(removedRow(planId, studentId, bn.getSeq()));
                }
            }
        }

        // 方向 diff
        TrainDirectionDTO baseDir = baseDirection(planId);
        TrainDirectionDTO inDir = req == null ? null : req.getDirection();
        boolean dirDiffers = dirDiffers(baseDir, inDir);

        // 覆盖写：先清后插
        overrideMapper.delete(new LambdaQueryWrapper<TrainStudentOverride>()
                .eq(TrainStudentOverride::getPlanId, planId)
                .eq(TrainStudentOverride::getStudentId, studentId));
        OffsetDateTime now = OffsetDateTime.now();
        for (TrainStudentOverride r : rows) {
            r.setCreatedAt(now);
            r.setUpdatedAt(now);
            overrideMapper.insert(r);
        }
        dirMapper.delete(new LambdaQueryWrapper<TrainStudentDir>()
                .eq(TrainStudentDir::getPlanId, planId)
                .eq(TrainStudentDir::getStudentId, studentId));
        if (dirDiffers && inDir != null) {
            TrainStudentDir d = new TrainStudentDir();
            d.setPlanId(planId);
            d.setStudentId(studentId);
            d.setTagIds(writeTagIds(inDir.getTagIds()));
            d.setDifficultyMin(inDir.getDifficultyMin());
            d.setDifficultyMax(inDir.getDifficultyMax());
            d.setDescription(blankToNull(inDir.getDescription()));
            d.setIntent(blankToNull(inDir.getIntent()));
            d.setUpdatedAt(now);
            dirMapper.insert(d);
        }
    }

    /** 清除某学生的个人覆盖（回到纯继承）。 */
    @Transactional
    public void clear(Long planId, Long studentId) {
        overrideMapper.delete(new LambdaQueryWrapper<TrainStudentOverride>()
                .eq(TrainStudentOverride::getPlanId, planId)
                .eq(TrainStudentOverride::getStudentId, studentId));
        dirMapper.delete(new LambdaQueryWrapper<TrainStudentDir>()
                .eq(TrainStudentDir::getPlanId, planId)
                .eq(TrainStudentDir::getStudentId, studentId));
    }

    /**
     * 清除该计划下<b>所有</b>学生的个人覆盖（含节点覆盖与方向覆盖）。
     * 用于班级基础变更且教师选择「让已单独调整的学生跟随」时——语义为「清除覆盖、改为跟随班级基础」。
     */
    @Transactional
    public void clearPlan(Long planId) {
        if (planId == null) {
            return;
        }
        overrideMapper.delete(new LambdaQueryWrapper<TrainStudentOverride>()
                .eq(TrainStudentOverride::getPlanId, planId));
        dirMapper.delete(new LambdaQueryWrapper<TrainStudentDir>()
                .eq(TrainStudentDir::getPlanId, planId));
    }

    /** 只保存该生方向覆盖（供「单独生成」落方向）。 */
    @Transactional
    public void saveDirection(Long planId, Long studentId, TrainDirectionDTO dir) {
        dirMapper.delete(new LambdaQueryWrapper<TrainStudentDir>()
                .eq(TrainStudentDir::getPlanId, planId)
                .eq(TrainStudentDir::getStudentId, studentId));
        if (dir == null) {
            return;
        }
        TrainStudentDir d = new TrainStudentDir();
        d.setPlanId(planId);
        d.setStudentId(studentId);
        d.setTagIds(writeTagIds(dir.getTagIds()));
        d.setDifficultyMin(dir.getDifficultyMin());
        d.setDifficultyMax(dir.getDifficultyMax());
        d.setDescription(blankToNull(dir.getDescription()));
        d.setIntent(blankToNull(dir.getIntent()));
        d.setUpdatedAt(OffsetDateTime.now());
        dirMapper.insert(d);
    }

    /** 用给定节点草稿整体覆盖该生的课次行（供「单独生成」后保存；节点全量落覆盖行）。 */
    @Transactional
    public void replaceNodes(Long planId, Long studentId, List<TrainNode> effNodes,
                             Map<Long, List<TrainNodeProblem>> effProblems) {
        overrideMapper.delete(new LambdaQueryWrapper<TrainStudentOverride>()
                .eq(TrainStudentOverride::getPlanId, planId)
                .eq(TrainStudentOverride::getStudentId, studentId));
        OffsetDateTime now = OffsetDateTime.now();
        for (TrainNode n : effNodes) {
            TrainStudentOverride r = new TrainStudentOverride();
            r.setPlanId(planId);
            r.setStudentId(studentId);
            r.setSeq(n.getSeq());
            r.setTitle(n.getTitle());
            r.setTarget(n.getTarget());
            r.setUnlock(n.getUnlock());
            r.setRemoved(false);
            List<TrainNodeProblem> ps = effProblems.getOrDefault(n.getId(), List.of());
            List<Map<String, Object>> arr = new ArrayList<>();
            for (TrainNodeProblem p : ps) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("problemId", p.getProblemId());
                x.put("required", p.getRequired());
                x.put("target", p.getTarget());
                x.put("sortOrder", p.getSortOrder());
                arr.add(x);
            }
            r.setProblems(writeJson(arr));
            r.setCreatedAt(now);
            r.setUpdatedAt(now);
            overrideMapper.insert(r);
        }
        // 班级有、但该生生成结果里没有的课次 → 删掉
        for (TrainNode bn : baseNodes(planId)) {
            boolean present = false;
            for (TrainNode n : effNodes) {
                if (bn.getSeq() != null && bn.getSeq().equals(n.getSeq())) {
                    present = true;
                    break;
                }
            }
            if (!present && bn.getSeq() != null) {
                TrainStudentOverride r = removedRow(planId, studentId, bn.getSeq());
                r.setCreatedAt(now);
                r.setUpdatedAt(now);
                overrideMapper.insert(r);
            }
        }
    }

    // ==================================================================
    // 基础节点
    // ==================================================================

    public List<TrainNode> baseNodes(Long planId) {
        return nodeMapper.selectList(new LambdaQueryWrapper<TrainNode>()
                .eq(TrainNode::getPlanId, planId)
                .orderByAsc(TrainNode::getSeq).orderByAsc(TrainNode::getId));
    }

    private Map<Long, List<TrainNodeProblem>> baseProblems(List<TrainNode> nodes) {
        Map<Long, List<TrainNodeProblem>> map = new LinkedHashMap<>();
        List<Long> ids = new ArrayList<>();
        for (TrainNode n : nodes) {
            ids.add(n.getId());
        }
        if (ids.isEmpty()) {
            return map;
        }
        for (TrainNodeProblem np : nodeProblemMapper.selectList(new LambdaQueryWrapper<TrainNodeProblem>()
                .in(TrainNodeProblem::getNodeId, ids)
                .orderByAsc(TrainNodeProblem::getSortOrder).orderByAsc(TrainNodeProblem::getId))) {
            map.computeIfAbsent(np.getNodeId(), k -> new ArrayList<>()).add(np);
        }
        return map;
    }

    // ==================================================================
    // diff / 辅助
    // ==================================================================

    private boolean differs(TrainNode base, List<TrainNodeProblem> baseProblems,
                            TrainStudentOverrideRequest.NodeOverride no) {
        if (!eq(base.getTitle(), blankToNull(no.getTitle()))) {
            return true;
        }
        if (!eq(base.getTarget(), blankToNull(no.getTarget()))) {
            return true;
        }
        if (no.getUnlock() != null && !no.getUnlock().isBlank()
                && !eq(base.getUnlock(), no.getUnlock().trim())) {
            return true;
        }
        List<TrainNodeProblem> in = problemsOf(no);
        if (in.size() != baseProblems.size()) {
            return true;
        }
        for (int i = 0; i < in.size(); i++) {
            TrainNodeProblem a = baseProblems.get(i);
            TrainNodeProblem b = in.get(i);
            if (!java.util.Objects.equals(a.getProblemId(), b.getProblemId())) {
                return true;
            }
            boolean ra = a.getRequired() == null || a.getRequired();
            boolean rb = b.getRequired() == null || b.getRequired();
            if (ra != rb) {
                return true;
            }
        }
        return false;
    }

    private List<TrainNodeProblem> problemsOf(TrainStudentOverrideRequest.NodeOverride no) {
        List<TrainNodeProblem> out = new ArrayList<>();
        if (no.getProblems() == null) {
            return out;
        }
        Set<Long> seen = new LinkedHashSet<>();
        int order = 0;
        for (TrainStudentOverrideRequest.NodeProblem p : no.getProblems()) {
            if (p == null || p.getProblemId() == null || !seen.add(p.getProblemId())) {
                continue;
            }
            TrainNodeProblem np = new TrainNodeProblem();
            np.setProblemId(p.getProblemId());
            np.setRequired(p.getRequired() == null || p.getRequired());
            np.setTarget(p.getTarget());
            np.setSortOrder(order++);
            out.add(np);
        }
        return out;
    }

    private boolean dirDiffers(TrainDirectionDTO base, TrainDirectionDTO in) {
        if (in == null) {
            return false;
        }
        if (in.getTagIds() == null && in.getDifficultyMin() == null
                && in.getDifficultyMax() == null && isBlank(in.getDescription()) && isBlank(in.getIntent())) {
            return false;
        }
        Set<Long> a = new LinkedHashSet<>(base.getTagIds() == null ? List.of() : base.getTagIds());
        Set<Long> b = new LinkedHashSet<>(in.getTagIds() == null ? List.of() : in.getTagIds());
        if (!a.equals(b)) {
            return true;
        }
        if (!eqInt(base.getDifficultyMin(), in.getDifficultyMin(), base.getDifficultyMin())) {
            return true;
        }
        if (!eqInt(base.getDifficultyMax(), in.getDifficultyMax(), base.getDifficultyMax())) {
            return true;
        }
        if (!eq(base.getDescription(), in.getDescription())) {
            return true;
        }
        return !eq(base.getIntent(), in.getIntent());
    }

    private static boolean eqInt(Integer base, Integer in, Integer baseFallback) {
        int b = baseFallback == null ? (base == null ? 1 : base) : baseFallback;
        int i = in == null ? b : in;
        return b == i;
    }

    private TrainNode synthNode(Long id, Long planId, Integer seq, TrainStudentOverride ov, TrainNode base) {
        TrainNode n = new TrainNode();
        n.setId(id);
        n.setPlanId(planId);
        n.setSeq(seq);
        n.setTitle(ov.getTitle() != null ? ov.getTitle() : (base == null ? null : base.getTitle()));
        n.setTarget(ov.getTarget() != null ? ov.getTarget() : (base == null ? null : base.getTarget()));
        String unlock = ov.getUnlock();
        if (unlock == null || unlock.isBlank()) {
            unlock = base == null || base.getUnlock() == null || base.getUnlock().isBlank()
                    ? TrainProgressService.UNLOCK_PREV_DONE : base.getUnlock();
        }
        n.setUnlock(unlock);
        n.setStatus(base == null ? "draft" : base.getStatus());
        n.setCreatedAt(base == null ? null : base.getCreatedAt());
        n.setUpdatedAt(base == null ? null : base.getUpdatedAt());
        return n;
    }

    private TrainStudentOverride removedRow(Long planId, Long studentId, Integer seq) {
        TrainStudentOverride r = new TrainStudentOverride();
        r.setPlanId(planId);
        r.setStudentId(studentId);
        r.setSeq(seq);
        r.setRemoved(true);
        return r;
    }

    private TrainStudentOverride nodeRow(Long planId, Long studentId, Integer seq, String title,
                                         String target, String unlock, String problemsJson) {
        TrainStudentOverride r = new TrainStudentOverride();
        r.setPlanId(planId);
        r.setStudentId(studentId);
        r.setSeq(seq);
        r.setTitle(title);
        r.setTarget(target);
        r.setUnlock(unlock);
        r.setProblems(problemsJson);
        r.setRemoved(false);
        return r;
    }

    public List<TrainNodeProblem> parseProblems(Long nodeId, String json) {
        List<TrainNodeProblem> out = new ArrayList<>();
        List<Map<String, Object>> arr = readJsonArray(json);
        int order = 0;
        for (Map<String, Object> m : arr) {
            Long pid = asLong(m.get("problemId"));
            if (pid == null) {
                continue;
            }
            TrainNodeProblem np = new TrainNodeProblem();
            np.setNodeId(nodeId);
            np.setProblemId(pid);
            Object rq = m.get("required");
            np.setRequired(rq == null || Boolean.parseBoolean(String.valueOf(rq)));
            np.setTarget(m.get("target") == null ? null : String.valueOf(m.get("target")));
            Integer so = asInt(m.get("sortOrder"));
            np.setSortOrder(so == null ? order : so);
            out.add(np);
            order++;
        }
        return out;
    }

    private String writeProblems(TrainStudentOverrideRequest.NodeOverride no) {
        List<Map<String, Object>> arr = new ArrayList<>();
        int order = 0;
        if (no.getProblems() != null) {
            Set<Long> seen = new LinkedHashSet<>();
            for (TrainStudentOverrideRequest.NodeProblem p : no.getProblems()) {
                if (p == null || p.getProblemId() == null || !seen.add(p.getProblemId())) {
                    continue;
                }
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("problemId", p.getProblemId());
                x.put("required", p.getRequired() == null || p.getRequired());
                x.put("target", p.getTarget());
                x.put("sortOrder", order++);
                arr.add(x);
            }
        }
        return writeJson(arr);
    }

    private TrainDirectionDTO toDTO(TrainStudentDir d) {
        TrainDirectionDTO vo = new TrainDirectionDTO();
        vo.setTagIds(readTagIds(d.getTagIds()));
        vo.setDifficultyMin(d.getDifficultyMin());
        vo.setDifficultyMax(d.getDifficultyMax());
        vo.setDescription(d.getDescription());
        vo.setIntent(d.getIntent());
        return vo;
    }

    public List<Long> readTagIds(String json) {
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

    public String writeTagIds(List<Long> ids) {
        try {
            return objectMapper.writeValueAsString(ids == null ? List.of() : ids);
        } catch (Exception e) {
            return "[]";
        }
    }

    private String writeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            return "[]";
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> readJsonArray(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Map<String, Object>> list = objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {
            });
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static boolean eq(String a, String b) {
        String x = a == null ? "" : a.trim();
        String y = b == null ? "" : b.trim();
        return x.equals(y);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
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

    /** 合并结果。 */
    public static class MergedPlan {
        public List<TrainNode> nodes = new ArrayList<>();
        public Map<Long, List<TrainNodeProblem>> problems = new LinkedHashMap<>();
        public TrainDirectionDTO direction = new TrainDirectionDTO();
        public boolean overridden = false;
    }
}
