package com.ojtime.web.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.plan.dto.KpCountRow;
import com.ojtime.web.plan.dto.KpRefCountRow;
import com.ojtime.web.plan.dto.KpSortRequest;
import com.ojtime.web.plan.dto.KpUpsertRequest;
import com.ojtime.web.plan.dto.KpVO;
import com.ojtime.web.plan.entity.Kp;
import com.ojtime.web.plan.entity.KpPrereq;
import com.ojtime.web.plan.exception.KpCycleException;
import com.ojtime.web.plan.mapper.ClassKpTaughtMapper;
import com.ojtime.web.plan.mapper.KpMapper;
import com.ojtime.web.plan.mapper.KpPrereqMapper;
import com.ojtime.web.plan.mapper.ProblemKpMapper;
import com.ojtime.web.plan.mapper.StudentKpMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 知识点（kp）维护服务 —— B2。
 *
 * <p>要点：</p>
 * <ul>
 *   <li>名称唯一（{@code uq_kp_name} 是「含软删行」的真唯一约束，所以新增/改名遇到
 *       同名软删行时会自动「复活」而不是撞库）。</li>
 *   <li>前置关系保存 = 同一事务内全量替换某点的前置边；替换前在内存里对新图跑 DFS
 *       全图环检测，检出环时抛出 {@link KpCycleException}（带环上名称链）。</li>
 *   <li>删除 = 软删；有 {@code problem_kp} 标注、{@code student_kp} 状态、
 *       {@code class_kp_taught} 讲授记录时拒绝并说明引用数量（站长口径）。</li>
 * </ul>
 */
@Service
public class KpService {

    private final KpMapper kpMapper;
    private final KpPrereqMapper prereqMapper;
    private final ProblemKpMapper problemKpMapper;
    private final StudentKpMapper studentKpMapper;
    private final ClassKpTaughtMapper classKpTaughtMapper;

    public KpService(KpMapper kpMapper,
                     KpPrereqMapper prereqMapper,
                     ProblemKpMapper problemKpMapper,
                     StudentKpMapper studentKpMapper,
                     ClassKpTaughtMapper classKpTaughtMapper) {
        this.kpMapper = kpMapper;
        this.prereqMapper = prereqMapper;
        this.problemKpMapper = problemKpMapper;
        this.studentKpMapper = studentKpMapper;
        this.classKpTaughtMapper = classKpTaughtMapper;
    }

    // ================================================================
    // 查询
    // ================================================================

    /**
     * 全量知识点列表（按 sort_order、id 升序）。
     *
     * @param withCount 是否统计标注题数 / 学生状态数（看板/列表默认要）
     * @param withPrereq 是否带前置边
     */
    public List<KpVO> list(boolean withCount, boolean withPrereq) {
        PermissionService.requireAny(PermKeys.PLAN_KP_MANAGE, PermKeys.PLAN_BOARD_VIEW);
        return buildList(withCount, withPrereq);
    }

    /** 内部构建（导入后返回清单也复用；不做权限校验，调用方负责）。 */
    public List<KpVO> buildList(boolean withCount, boolean withPrereq) {
        List<Kp> all = kpMapper.selectList(new LambdaQueryWrapper<Kp>()
                .eq(Kp::getDeleted, false)
                .orderByAsc(Kp::getSortOrder)
                .orderByAsc(Kp::getId));
        Map<Long, KpVO> byId = new LinkedHashMap<>();
        for (Kp k : all) {
            KpVO vo = new KpVO();
            vo.setId(k.getId());
            vo.setName(k.getName());
            vo.setSortOrder(k.getSortOrder() == null ? 0 : k.getSortOrder());
            byId.put(k.getId(), vo);
        }
        if (withCount) {
            Map<Long, KpCountRow> counts = new HashMap<>();
            for (KpCountRow r : kpMapper.countProblemsByKp()) {
                counts.put(r.getKpId(), r);
            }
            Map<Long, Long> studentCounts = new HashMap<>();
            for (KpRefCountRow r : studentKpMapper.countByKp()) {
                studentCounts.put(r.getKpId(), r.getCnt() == null ? 0L : r.getCnt());
            }
            Map<Long, Long> taughtCounts = new HashMap<>();
            for (KpRefCountRow r : classKpTaughtMapper.countByKp()) {
                taughtCounts.put(r.getKpId(), r.getCnt() == null ? 0L : r.getCnt());
            }
            for (KpVO vo : byId.values()) {
                KpCountRow c = counts.get(vo.getId());
                vo.setProblemCount(c == null || c.getTotal() == null ? 0 : c.getTotal());
                vo.setBasicCount(c == null || c.getBasic() == null ? 0 : c.getBasic());
                vo.setAdvCount(c == null || c.getAdv() == null ? 0 : c.getAdv());
                vo.setStudentStateCount(studentCounts.getOrDefault(vo.getId(), 0L));
                vo.setTaughtCount(taughtCounts.getOrDefault(vo.getId(), 0L));
            }
        }
        if (withPrereq) {
            Map<Long, List<Long>> preMap = new HashMap<>();
            for (KpPrereq e : prereqMapper.selectList(null)) {
                if (byId.containsKey(e.getKpId())) {
                    preMap.computeIfAbsent(e.getKpId(), k -> new ArrayList<>()).add(e.getPrereqKpId());
                }
            }
            for (KpVO vo : byId.values()) {
                List<Long> ids = preMap.getOrDefault(vo.getId(), List.of());
                ids = new ArrayList<>(ids);
                ids.sort(Comparator.naturalOrder());
                vo.setPrereqKpIds(ids);
                List<String> names = new ArrayList<>(ids.size());
                for (Long id : ids) {
                    KpVO p = byId.get(id);
                    names.add(p == null ? ("#" + id) : p.getName());
                }
                vo.setPrereqNames(names);
            }
        }
        return new ArrayList<>(byId.values());
    }

    // ================================================================
    // 新增 / 修改 / 删除 / 排序
    // ================================================================

    /** 新增知识点（可选带前置）。 */
    @Audit(action = "plan.kp.create", targetType = "kp")
    @Transactional
    public KpVO create(KpUpsertRequest req) {
        PermissionService.require(PermKeys.PLAN_KP_MANAGE, "仅教练/管理员可维护知识点");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String name = requireName(req.getName());
        List<Long> prereqIds = normalizePrereqIds(req.getPrereqKpIds(), null);

        Kp existing = findAnyByName(name);
        if (existing != null && !Boolean.TRUE.equals(existing.getDeleted())) {
            throw new IllegalArgumentException("知识点名称已存在：" + name);
        }
        // 校验前置存在（新点不可能是自己的前置，无需自环判断）
        requireKpsExist(prereqIds, null);
        // 新点没有出边，加入前置边不会成环（前置图本身无环——每次写入都校验）
        Integer sort = req.getSortOrder();
        if (sort == null) {
            Integer max = kpMapper.maxSortOrder();
            sort = (max == null ? 0 : max) + 10;
        }

        Kp kp;
        if (existing != null) {
            // 复活同名软删行，避免撞 uq_kp_name（该唯一约束包含软删行）
            kp = existing;
            kp.setDeleted(false);
            kp.setSortOrder(sort);
            kpMapper.updateById(kp);
            prereqMapper.deleteAllByKp(kp.getId());
        } else {
            kp = new Kp();
            kp.setName(name);
            kp.setSortOrder(sort);
            kp.setDeleted(false);
            kpMapper.insert(kp);
        }
        insertPrereq(kp.getId(), prereqIds);
        List<KpVO> list = buildList(true, true);
        return list.stream().filter(v -> v.getId().equals(kp.getId())).findFirst()
                .orElseThrow(() -> new IllegalStateException("知识点写入后未查到"));
    }

    /** 修改知识点（改名 / 排序 / 全量替换前置）。 */
    @Audit(action = "plan.kp.update", targetType = "kp", idArg = 0)
    @Transactional
    public KpVO update(Long id, KpUpsertRequest req) {
        PermissionService.require(PermKeys.PLAN_KP_MANAGE, "仅教练/管理员可维护知识点");
        Kp kp = requireKp(id);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (req.getName() != null) {
            String name = requireName(req.getName());
            Kp sameName = findAnyByName(name);
            if (sameName != null && !sameName.getId().equals(id)) {
                throw new IllegalArgumentException("知识点名称已存在：" + name);
            }
            kp.setName(name);
        }
        if (req.getSortOrder() != null) {
            kp.setSortOrder(req.getSortOrder());
        }
        kpMapper.updateById(kp);

        if (req.getPrereqKpIds() != null) {
            List<Long> prereqIds = normalizePrereqIds(req.getPrereqKpIds(), id);
            requireKpsExist(prereqIds, id);
            // 全量替换前先对「替换后的整图」做环检测
            Map<Long, List<Long>> graph = loadPrereqGraphExcluding(id);
            graph.put(id, prereqIds);
            requireNoCycle(graph);
            prereqMapper.deleteByKpId(id);
            insertPrereq(id, prereqIds);
        }
        List<KpVO> list = buildList(true, true);
        return list.stream().filter(v -> v.getId().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalStateException("知识点写入后未查到"));
    }

    /** 删除知识点（软删；有引用时拒绝）。 */
    @Audit(action = "plan.kp.delete", targetType = "kp", idArg = 0)
    @Transactional
    public void delete(Long id) {
        PermissionService.require(PermKeys.PLAN_KP_MANAGE, "仅教练/管理员可维护知识点");
        Kp kp = requireKp(id);

        long labeled = countLabeledProblems(id);
        long students = studentKpMapper.selectCount(new LambdaQueryWrapper<com.ojtime.web.plan.entity.StudentKp>()
                .eq(com.ojtime.web.plan.entity.StudentKp::getKpId, id));
        long taught = classKpTaughtMapper.selectCount(new LambdaQueryWrapper<com.ojtime.web.plan.entity.ClassKpTaught>()
                .eq(com.ojtime.web.plan.entity.ClassKpTaught::getKpId, id));

        List<String> reasons = new ArrayList<>();
        if (labeled > 0) {
            reasons.add("仍有 " + labeled + " 道题标注到该知识点（先在题目标注页改挂/取消）");
        }
        if (students > 0) {
            reasons.add("已有 " + students + " 名学生的学习状态记录");
        }
        if (taught > 0) {
            reasons.add("已被 " + taught + " 个班级勾选为已讲授");
        }
        if (!reasons.isEmpty()) {
            throw new IllegalArgumentException("不能删除知识点「" + kp.getName() + "」：" + String.join("；", reasons));
        }

        prereqMapper.deleteAllByKp(id);
        kp.setDeleted(true);
        kpMapper.updateById(kp);
    }

    /** 单个排序号调整。 */
    @Audit(action = "plan.kp.sort", targetType = "kp", idArg = 0)
    @Transactional
    public void updateSort(Long id, Integer sortOrder) {
        PermissionService.require(PermKeys.PLAN_KP_MANAGE, "仅教练/管理员可维护知识点");
        if (sortOrder == null) {
            throw new IllegalArgumentException("sortOrder 不能为空");
        }
        Kp kp = requireKp(id);
        kp.setSortOrder(sortOrder);
        kpMapper.updateById(kp);
    }

    /** 批量排序号调整（同事务，逐条校验）。 */
    @Audit(action = "plan.kp.sort.batch", targetType = "kp")
    @Transactional
    public int updateSortBatch(KpSortRequest req) {
        PermissionService.require(PermKeys.PLAN_KP_MANAGE, "仅教练/管理员可维护知识点");
        if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
            throw new IllegalArgumentException("items 不能为空");
        }
        int n = 0;
        for (KpSortRequest.Item it : req.getItems()) {
            if (it == null || it.getId() == null || it.getSortOrder() == null) {
                throw new IllegalArgumentException("items 每项必须包含 id 与 sortOrder");
            }
            Kp kp = requireKp(it.getId());
            kp.setSortOrder(it.getSortOrder());
            kpMapper.updateById(kp);
            n++;
        }
        return n;
    }

    // ================================================================
    // 环检测（有向图：kp → 前置）
    // ================================================================

    /**
     * 全图环检测；检出环时抛 {@link KpCycleException}（消息与 data 都带环上名称链）。
     *
     * <p>规模 40~60 节点，每次写入全量 DFS 成本可忽略，换来「任何一次写入都不会
     * 把图弄成有环」的强保证（不依赖增量判断）。</p>
     */
    public void requireNoCycle(Map<Long, List<Long>> graph) {
        Map<Long, String> names = kpNames();
        Map<Long, Integer> color = new HashMap<>();
        for (Long start : graph.keySet()) {
            if (color.getOrDefault(start, 0) != 0) {
                continue;
            }
            List<Long> cycle = dfsFindCycle(start, graph, color, new ArrayDeque<>());
            if (cycle != null) {
                List<String> chain = new ArrayList<>(cycle.size());
                for (Long n : cycle) {
                    chain.add(names.getOrDefault(n, "#" + n));
                }
                throw new KpCycleException("知识点前置关系存在环：" + String.join(" → ", chain), chain);
            }
        }
    }

    /** DFS 找环，返回环上的节点序列（末尾回到起点）；无环返回 null。 */
    private List<Long> dfsFindCycle(Long u,
                                    Map<Long, List<Long>> graph,
                                    Map<Long, Integer> color,
                                    Deque<Long> path) {
        color.put(u, 1);
        path.addLast(u);
        for (Long v : graph.getOrDefault(u, List.of())) {
            int c = color.getOrDefault(v, 0);
            if (c == 1) {
                // 回边：从 path 中的 v 到当前 u 构成环
                List<Long> cycle = new ArrayList<>();
                boolean started = false;
                for (Long n : path) {
                    if (n.equals(v)) {
                        started = true;
                    }
                    if (started) {
                        cycle.add(n);
                    }
                }
                cycle.add(v);
                return cycle;
            }
            if (c == 0) {
                List<Long> r = dfsFindCycle(v, graph, color, path);
                if (r != null) {
                    return r;
                }
            }
        }
        path.removeLast();
        color.put(u, 2);
        return null;
    }

    /** 载入全图前置关系（仅未删知识点），并剔除某点的出边。 */
    private Map<Long, List<Long>> loadPrereqGraphExcluding(Long excludeKpId) {
        Set<Long> alive = new HashSet<>();
        for (Kp k : kpMapper.selectList(new LambdaQueryWrapper<Kp>().eq(Kp::getDeleted, false))) {
            alive.add(k.getId());
        }
        Map<Long, List<Long>> graph = new LinkedHashMap<>();
        for (Long id : alive) {
            graph.put(id, new ArrayList<>());
        }
        for (KpPrereq e : prereqMapper.selectList(null)) {
            if (!alive.contains(e.getKpId()) || !alive.contains(e.getPrereqKpId())) {
                continue;
            }
            if (excludeKpId != null && excludeKpId.equals(e.getKpId())) {
                continue;
            }
            graph.computeIfAbsent(e.getKpId(), k -> new ArrayList<>()).add(e.getPrereqKpId());
        }
        return graph;
    }

    /** 全部知识点（含软删）id → 名称，用于环路径展示。 */
    private Map<Long, String> kpNames() {
        Map<Long, String> names = new HashMap<>();
        for (Kp k : kpMapper.selectList(null)) {
            names.put(k.getId(), k.getName());
        }
        return names;
    }

    // ================================================================
    // 内部工具
    // ================================================================

    private Kp requireKp(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("知识点 id 不能为空");
        }
        Kp kp = kpMapper.selectById(id);
        if (kp == null || Boolean.TRUE.equals(kp.getDeleted())) {
            throw new IllegalArgumentException("知识点不存在或已删除：" + id);
        }
        return kp;
    }

    /** 含软删行按名称精确查（uq_kp_name 覆盖软删行）。 */
    private Kp findAnyByName(String name) {
        List<Kp> rows = kpMapper.selectList(new LambdaQueryWrapper<Kp>().eq(Kp::getName, name));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private String requireName(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("知识点名称不能为空");
        }
        String name = raw.trim();
        if (name.length() > 64) {
            throw new IllegalArgumentException("知识点名称最长 64 个字符");
        }
        return name;
    }

    private List<Long> normalizePrereqIds(List<Long> raw, Long selfId) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<Long> set = new LinkedHashSet<>();
        for (Long id : raw) {
            if (id == null) {
                continue;
            }
            if (selfId != null && selfId.equals(id)) {
                throw new IllegalArgumentException("知识点不能把自己设为前置");
            }
            set.add(id);
        }
        return new ArrayList<>(set);
    }

    private void requireKpsExist(List<Long> ids, Long selfId) {
        if (ids.isEmpty()) {
            return;
        }
        Set<Long> found = new HashSet<>();
        for (Kp k : kpMapper.selectBatchIds(ids)) {
            if (!Boolean.TRUE.equals(k.getDeleted())) {
                found.add(k.getId());
            }
        }
        for (Long id : ids) {
            if (!found.contains(id)) {
                throw new IllegalArgumentException("前置知识点不存在或已删除：" + id);
            }
        }
    }

    private void insertPrereq(Long kpId, List<Long> prereqIds) {
        for (Long pre : prereqIds) {
            KpPrereq e = new KpPrereq();
            e.setKpId(kpId);
            e.setPrereqKpId(pre);
            prereqMapper.insert(e);
        }
    }

    private long countLabeledProblems(Long kpId) {
        Long c = problemKpMapper.selectCount(new LambdaQueryWrapper<com.ojtime.web.plan.entity.ProblemKp>()
                .eq(com.ojtime.web.plan.entity.ProblemKp::getKpId, kpId));
        return c == null ? 0L : c;
    }
}
