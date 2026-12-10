package com.ojtime.web.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.plan.dto.KpImportRequest;
import com.ojtime.web.plan.dto.KpImportVO;
import com.ojtime.web.plan.dto.PlanProblemBriefRow;
import com.ojtime.web.plan.dto.PlanProblemTagRow;
import com.ojtime.web.plan.dto.PlanTagRow;
import com.ojtime.web.plan.entity.Kp;
import com.ojtime.web.plan.entity.ProblemKp;
import com.ojtime.web.plan.enums.KpLevel;
import com.ojtime.web.plan.mapper.KpMapper;
import com.ojtime.web.plan.mapper.PlanTagReadMapper;
import com.ojtime.web.plan.mapper.ProblemKpMapper;
import com.ojtime.web.plan.setting.PlanSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 从标签库导入知识点 —— B2（POST /api/admin/kps/import-from-tags）。
 *
 * <p><b>站长口径</b>：</p>
 * <ul>
 *   <li>只导入 {@code dimension='knowledge'} 的标签；赛事（year/source）与题型（type）
 *       维度一律不导入，预览里逐条给出排除原因。</li>
 *   <li>非叶子节点（大类，如「数据结构」「搜索」）默认排除，教练可显式勾选强制导入。</li>
 *   <li>导入 <b>不</b> 继承 tag 父子关系为 {@code kp_prereq} 前置边（前置由教练显式维护）。</li>
 *   <li>每题只归一个知识点：多标签命中时取 {@code tag.sort_order} 最大（最靠后最具体）；
 *       相同则取层级更深者（level 大），再相同取 id 大者（保证确定性）。</li>
 *   <li>难度批量转换：{@code difficulty ≤ 阈值 → basic}，否则 {@code adv}；
 *       {@code difficulty IS NULL} 的题 <b>跳过</b> 不写标注（列入预览明细）。</li>
 * </ul>
 *
 * <p><b>dryRun 与落库共用同一套计划构建函数</b>（{@link #buildPlan}），保证预览与
 * 实际写入结果逐题一致；落库只是在此基础上多一步「按名称复用/新建 kp + upsert 标注」。</p>
 */
@Service
public class KpImportService {

    private static final Logger log = LoggerFactory.getLogger(KpImportService.class);

    /**
     * 常见「大类」名称（即使被误标为叶子也建议排除）。
     * 只收真正粒度过粗的顶层名；像「线性DP」「线段树」「最短路」这类都是可用叶子，不能放进来自伤。
     */
    private static final Set<String> GENERIC_NAMES = Set.of(
            "数据结构", "算法", "搜索", "动态规划", "图论", "数学", "字符串", "计算几何",
            "基础算法", "综合技巧", "语言基础", "杂项", "赛事", "其他");

    /** 赛事名特征（防止 knowledge 维度里混入赛事标签）。 */
    private static final Pattern CONTEST_PATTERN = Pattern.compile(
            "(?i).*(CSP|NOIP|NOI|IOI|WC|CTSC|APIO|ICPC|CCPC|USACO|Codeforces|AtCoder|GESP|蓝桥|省选|联赛|集训队|互测|选拔).*");

    private final PlanTagReadMapper tagReadMapper;
    private final KpMapper kpMapper;
    private final ProblemKpMapper problemKpMapper;
    private final PlanSettings planSettings;

    public KpImportService(PlanTagReadMapper tagReadMapper,
                           KpMapper kpMapper,
                           ProblemKpMapper problemKpMapper,
                           PlanSettings planSettings) {
        this.tagReadMapper = tagReadMapper;
        this.kpMapper = kpMapper;
        this.problemKpMapper = problemKpMapper;
        this.planSettings = planSettings;
    }

    // ================================================================
    // 入口（预览不写审计；落库走独立带事务+审计的方法，避免 self-invocation 失效）
    // ================================================================

    /** 预览（dryRun）：只读，不写库、不记审计。 */
    public KpImportVO preview(KpImportRequest req) {
        PermissionService.require(PermKeys.PLAN_LABEL_MANAGE, "仅教练/管理员可从标签导入知识点");
        KpImportRequest r = req == null ? new KpImportRequest() : req;
        int threshold = resolveThreshold(r.getThreshold());
        ImportPlan plan = buildPlan(r, threshold);
        plan.vo.setDryRun(true);
        plan.vo.setThreshold(threshold);
        plan.vo.getSummary().put("applied", false);
        return plan.vo;
    }

    /** 落库（dryRun=false）：单事务 + 审计。 */
    @Audit(action = "plan.kp.import", targetType = "kp")
    @Transactional
    public KpImportVO apply(KpImportRequest req) {
        PermissionService.require(PermKeys.PLAN_LABEL_MANAGE, "仅教练/管理员可从标签导入知识点");
        KpImportRequest r = req == null ? new KpImportRequest() : req;
        int threshold = resolveThreshold(r.getThreshold());

        ImportPlan plan = buildPlan(r, threshold);
        KpImportVO vo = plan.vo;
        vo.setDryRun(false);
        vo.setThreshold(threshold);
        applyPlan(plan, !Boolean.FALSE.equals(r.getOverwriteExistingLabel()));
        vo.getSummary().put("applied", true);
        log.info("plan.kp.import 落库完成：kp={} 新建/复用，标注={}，跳过(NULL难度)={}",
                plan.groups.size(), vo.getSummary().get("problemLabeled"),
                vo.getSummary().get("problemSkippedNullDifficulty"));
        return vo;
    }

    // ================================================================
    // 计划构建（dryRun 与落库共用）
    // ================================================================

    /** 一次导入的完整计划。 */
    private static class ImportPlan {
        final KpImportVO vo = new KpImportVO();
        final List<TagGroup> groups = new ArrayList<>();
        final Map<Long, TagGroup> groupOfTag = new HashMap<>();
        final List<KpImportVO.ProblemRow> applicable = new ArrayList<>();
    }

    /** 一个知识点来源（单标签或合并组）。 */
    private static class TagGroup {
        final List<PlanTagRow> tags = new ArrayList<>();
        String name;
        int sortOrder;
        KpImportVO.KpPlan view;
    }

    private ImportPlan buildPlan(KpImportRequest req, int threshold) {
        ImportPlan plan = new ImportPlan();
        KpImportVO vo = plan.vo;

        List<PlanTagRow> allTags = tagReadMapper.listTags();
        Map<Long, PlanTagRow> tagById = new LinkedHashMap<>();
        for (PlanTagRow t : allTags) {
            tagById.put(t.getTagId(), t);
        }

        // ---------- 1. 全量标签 + 建议排除标记 ----------
        List<KpImportVO.TagRow> rows = new ArrayList<>(allTags.size());
        Map<Long, KpImportVO.TagRow> rowById = new HashMap<>();
        for (PlanTagRow t : allTags) {
            KpImportVO.TagRow row = toRow(t);
            rows.add(row);
            rowById.put(t.getTagId(), row);
        }
        vo.setTags(rows);

        // ---------- 2. 选中集合 ----------
        Set<Long> selected = new LinkedHashSet<>();
        if (req.getTagIds() != null && !req.getTagIds().isEmpty()) {
            for (Long id : req.getTagIds()) {
                PlanTagRow t = tagById.get(id);
                if (t == null) {
                    throw new IllegalArgumentException("标签不存在或已删除：tagId=" + id);
                }
                if (!"knowledge".equals(t.getDimension())) {
                    throw new IllegalArgumentException("只能导入知识点标签（dimension=knowledge）：「"
                            + t.getName() + "」属于 " + t.getDimension() + " 维度，"
                            + "赛事/来源/题型标签不导入");
                }
                selected.add(id);
            }
        } else {
            // 默认：全部 knowledge 叶子标签中未被建议排除的
            for (PlanTagRow t : allTags) {
                KpImportVO.TagRow row = rowById.get(t.getTagId());
                if ("knowledge".equals(t.getDimension()) && Boolean.TRUE.equals(t.getIsLeaf())
                        && !row.isSuggestedExclude()) {
                    selected.add(t.getTagId());
                }
            }
        }

        // ---------- 3. 合并组 ----------
        Map<Long, TagGroup> groupOfTag = plan.groupOfTag;
        List<TagGroup> groups = plan.groups;
        if (req.getMergeGroups() != null) {
            for (List<Long> raw : req.getMergeGroups()) {
                if (raw == null || raw.isEmpty()) {
                    continue;
                }
                List<Long> members = new ArrayList<>(new LinkedHashSet<>(raw));
                for (Long id : members) {
                    PlanTagRow t = tagById.get(id);
                    if (t == null) {
                        throw new IllegalArgumentException("合并组中的标签不存在或已删除：tagId=" + id);
                    }
                    if (!"knowledge".equals(t.getDimension())) {
                        throw new IllegalArgumentException("合并组只能包含知识点标签：「" + t.getName()
                                + "」属于 " + t.getDimension() + " 维度");
                    }
                    if (groupOfTag.containsKey(id)) {
                        throw new IllegalArgumentException("标签在多个合并组中重复出现：tagId=" + id);
                    }
                    selected.add(id);
                }
                TagGroup g = new TagGroup();
                for (Long id : members) {
                    g.tags.add(tagById.get(id));
                    groupOfTag.put(id, g);
                }
                groups.add(g);
            }
        }
        // 未成组的单标签各自成组
        List<Long> orderedSelected = new ArrayList<>(selected);
        orderedSelected.sort(Comparator.comparingLong(x -> x));
        for (Long id : orderedSelected) {
            if (groupOfTag.containsKey(id)) {
                continue;
            }
            TagGroup g = new TagGroup();
            g.tags.add(tagById.get(id));
            groupOfTag.put(id, g);
            groups.add(g);
        }
        if (groups.isEmpty()) {
            throw new IllegalArgumentException("没有选中任何可导入的知识点标签");
        }

        // ---------- 4. 名称 + 排序号 ----------
        // 组间按「最靠前成员」的标签顺序排序，kp.sort_order = (i+1)*10，留出手工插空余量
        groups.sort(Comparator.comparing((TagGroup g) -> g.tags.get(0), SPECIFIC_ASC));
        Set<String> usedNames = new HashSet<>();
        for (int i = 0; i < groups.size(); i++) {
            TagGroup g = groups.get(i);
            g.name = resolveName(g, req.getNames());
            if (usedNames.contains(g.name)) {
                throw new IllegalArgumentException("导入后知识点名称重复：「" + g.name + "」，请用 names 重命名");
            }
            usedNames.add(g.name);
            g.sortOrder = (i + 1) * 10;

            KpImportVO.KpPlan p = new KpImportVO.KpPlan();
            p.setName(g.name);
            p.setSortOrder(g.sortOrder);
            p.setMerged(g.tags.size() > 1);
            for (PlanTagRow t : g.tags) {
                p.getTagIds().add(t.getTagId());
                p.getTagNames().add(t.getName());
            }
            g.view = p;
            vo.getKps().add(p);
        }

        // ---------- 5. 题目归属（多标签取最具体） ----------
        Map<Long, List<Long>> tagsOfProblem = new HashMap<>();
        for (PlanProblemTagRow rel : tagReadMapper.listKnowledgeProblemTags()) {
            tagsOfProblem.computeIfAbsent(rel.getProblemId(), k -> new ArrayList<>()).add(rel.getTagId());
        }
        Map<Long, PlanProblemBriefRow> problemById = new HashMap<>();
        for (PlanProblemBriefRow p : tagReadMapper.listProblems()) {
            problemById.put(p.getProblemId(), p);
        }

        int labeled = 0, skippedNull = 0, unassigned = 0;
        List<Long> problemIds = new ArrayList<>(tagsOfProblem.keySet());
        problemIds.sort(Comparator.naturalOrder());
        for (Long problemId : problemIds) {
            PlanProblemBriefRow p = problemById.get(problemId);
            if (p == null) {
                continue; // 已删题（关系行可能是历史残留）
            }
            List<PlanTagRow> candRows = new ArrayList<>();
            for (Long tagId : tagsOfProblem.get(problemId)) {
                if (selected.contains(tagId) && tagById.containsKey(tagId)) {
                    candRows.add(tagById.get(tagId));
                }
            }
            if (candRows.isEmpty()) {
                unassigned++;
                continue;
            }
            // 取 sort_order 最大；同序取层级更深；再同取 id 大
            candRows.sort(SPECIFIC_ASC);
            PlanTagRow winnerTag = candRows.get(candRows.size() - 1);
            List<Long> candidates = new ArrayList<>(candRows.size());
            for (PlanTagRow t : candRows) {
                candidates.add(t.getTagId());
            }
            Long winner = winnerTag.getTagId();
            TagGroup g = groupOfTag.get(winner);

            KpImportVO.ProblemRow row = new KpImportVO.ProblemRow();
            row.setProblemId(problemId);
            row.setPid(p.getPid());
            row.setTitle(p.getTitle());
            row.setDifficulty(p.getDifficulty());
            row.setCandidateTagIds(candidates);
            row.setWinnerTagId(winner);
            row.setKpName(g.name);
            if (p.getDifficulty() == null) {
                row.setSkipReason("difficulty 为 NULL，按口径跳过（请人工标注）");
                row.setLevel(null);
                skippedNull++;
                g.view.setSkippedNullDifficulty(g.view.getSkippedNullDifficulty() + 1);
                vo.getProblems().add(row);
            } else {
                String level = p.getDifficulty() <= threshold ? KpLevel.BASIC : KpLevel.ADV;
                row.setLevel(level);
                if (KpLevel.BASIC.equals(level)) {
                    g.view.setBasicCount(g.view.getBasicCount() + 1);
                } else {
                    g.view.setAdvCount(g.view.getAdvCount() + 1);
                }
                g.view.setProblemCount(g.view.getProblemCount() + 1);
                labeled++;
                plan.applicable.add(row);
                vo.getProblems().add(row);
            }
        }

        Map<String, Object> summary = vo.getSummary();
        summary.put("tagTotal", rows.size());
        summary.put("tagSelected", selected.size());
        summary.put("tagSuggestedExcluded", rows.stream().filter(KpImportVO.TagRow::isSuggestedExclude).count());
        summary.put("kpPlanned", groups.size());
        summary.put("problemTotal", problemById.size());
        summary.put("problemLabeled", labeled);
        summary.put("problemSkippedNullDifficulty", skippedNull);
        summary.put("problemUnassigned", unassigned);
        for (KpImportVO.TagRow row : rows) {
            row.setSelected(selected.contains(row.getTagId()));
        }
        return plan;
    }

    /** 落库：按名称复用/新建 kp，再 upsert 每题标注。 */
    private void applyPlan(ImportPlan plan, boolean overwriteExisting) {
        Map<String, Kp> byName = new HashMap<>();
        for (Kp k : kpMapper.selectList(new LambdaQueryWrapper<Kp>())) {
            byName.put(k.getName(), k);
        }
        Set<Long> alreadyLabeled = new HashSet<>();
        for (ProblemKp pk : problemKpMapper.selectList(null)) {
            alreadyLabeled.add(pk.getProblemId());
        }

        for (TagGroup g : plan.groups) {
            Kp kp = byName.get(g.name);
            if (kp != null) {
                if (Boolean.TRUE.equals(kp.getDeleted())) {
                    kp.setDeleted(false);
                    kpMapper.updateById(kp);
                }
                g.view.setKpId(kp.getId());
                g.view.setReusedExisting(true);
            } else {
                Kp created = new Kp();
                created.setName(g.name);
                created.setSortOrder(g.sortOrder);
                created.setDeleted(false);
                kpMapper.insert(created);
                byName.put(g.name, created);
                g.view.setKpId(created.getId());
            }
        }

        int written = 0;
        int skippedExisting = 0;
        for (KpImportVO.ProblemRow row : plan.applicable) {
            TagGroup g = plan.groupOfTag.get(row.getWinnerTagId());
            if (!overwriteExisting && alreadyLabeled.contains(row.getProblemId())) {
                row.setSkipReason("题目已有标注，本次未覆盖（overwriteExistingLabel=false）");
                skippedExisting++;
                continue;
            }
            problemKpMapper.upsertLabel(row.getProblemId(), g.view.getKpId(), row.getLevel());
            written++;
        }
        plan.vo.getSummary().put("problemWritten", written);
        plan.vo.getSummary().put("problemSkippedExisting", skippedExisting);
    }

    // ================================================================
    // 规则与工具
    // ================================================================

    /**
     * 「更具体」排序：sort_order 升序（null 最前）→ level 升序 → id 升序。
     * 取列表最后一个即「sort_order 最大、同序层级更深、再同 id 更大」的标签。
     */
    private static final Comparator<PlanTagRow> SPECIFIC_ASC =
            Comparator.comparingInt((PlanTagRow t) -> t.getSortOrder() == null ? Integer.MIN_VALUE : t.getSortOrder())
                    .thenComparingInt(t -> t.getLevel() == null ? 0 : t.getLevel())
                    .thenComparingLong(PlanTagRow::getTagId);

    private KpImportVO.TagRow toRow(PlanTagRow t) {
        KpImportVO.TagRow row = new KpImportVO.TagRow();
        row.setTagId(t.getTagId());
        row.setName(t.getName());
        row.setDimension(t.getDimension());
        row.setLevel(t.getLevel());
        row.setIsLeaf(t.getIsLeaf());
        row.setParentId(t.getParentId());
        row.setSortOrder(t.getSortOrder());
        row.setPath(t.getPath());
        row.setProblemCount(t.getProblemCount() == null ? 0 : t.getProblemCount());
        String reason = excludeReason(t, row.getProblemCount());
        row.setSuggestedExclude(reason != null);
        row.setExcludeReason(reason);
        return row;
    }

    /**
     * 建议排除规则（按优先级）：
     * <ol>
     *   <li>非 knowledge 维度（year=年份、source=赛事/来源、type=题型）→ 赛事类，不导入；</li>
     *   <li>非叶子节点（含子标签）→ 大类；</li>
     *   <li>名称命中赛事特征（CSP/NOIP/…）→ 疑似赛事；</li>
     *   <li>名称在通用大类名单（数据结构/搜索/…）→ 粒度过粗；</li>
     *   <li>关联题数为 0 → 暂无题目（可手动保留）。</li>
     * </ol>
     */
    private String excludeReason(PlanTagRow t, long problemCount) {
        String dim = t.getDimension() == null ? "" : t.getDimension();
        if (!"knowledge".equals(dim)) {
            if ("year".equals(dim)) {
                return "年份标签（赛事维度 year），不是知识点";
            }
            if ("source".equals(dim)) {
                return "赛事/来源标签（dimension=source），不导入";
            }
            if ("type".equals(dim)) {
                return "题型标签（dimension=type），不导入";
            }
            return "非知识点维度（dimension=" + dim + "），不导入";
        }
        if (Boolean.FALSE.equals(t.getIsLeaf())) {
            return "大类标签（含子标签），粒度过粗";
        }
        if (t.getName() != null && CONTEST_PATTERN.matcher(t.getName()).matches()) {
            return "疑似赛事名称标签";
        }
        if (t.getName() != null && GENERIC_NAMES.contains(t.getName())) {
            return "通用大类名称，粒度过粗";
        }
        if (problemCount <= 0) {
            return "暂无关联题目（可手动勾选保留）";
        }
        return null;
    }

    private String resolveName(TagGroup g, Map<Long, String> names) {
        if (names != null) {
            for (PlanTagRow t : g.tags) {
                String n = names.get(t.getTagId());
                if (n != null && !n.trim().isEmpty()) {
                    return checkName(n.trim());
                }
            }
        }
        if (g.tags.size() == 1) {
            return checkName(g.tags.get(0).getName());
        }
        StringBuilder sb = new StringBuilder();
        for (PlanTagRow t : g.tags) {
            if (sb.length() > 0) {
                sb.append('+');
            }
            sb.append(t.getName());
        }
        return checkName(sb.toString());
    }

    private String checkName(String name) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("知识点名称不能为空");
        }
        if (name.length() > 64) {
            throw new IllegalArgumentException("知识点名称最长 64 个字符：" + name);
        }
        return name;
    }

    private int resolveThreshold(Integer override) {
        int threshold = override != null ? override : planSettings.convertAdvMinDifficulty();
        if (threshold < 0 || threshold > 9) {
            throw new IllegalArgumentException("难度阈值必须在 0~9 之间：" + threshold);
        }
        return threshold;
    }
}
