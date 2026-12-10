package com.ojtime.web.knowledge.service;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.knowledge.dto.DataQualityOverviewVO;
import com.ojtime.web.knowledge.dto.DifficultyCountRow;
import com.ojtime.web.knowledge.dto.QualityGateVO;
import com.ojtime.web.knowledge.dto.RelevelCandidateVO;
import com.ojtime.web.knowledge.dto.RelevelRequest;
import com.ojtime.web.knowledge.mapper.DataQualityMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 数据质量服务（P1 数据地基 · D4 难度统一 + D11 数据质量看板）。
 *
 * <p>读（看板 / 分布 / 待重标清单）：需权限点 {@link PermKeys#STATS_VIEW}（教师可看，
 * 与「进度看板」同级；学生 403）。</p>
 * <p>写（批量重标难度）：需管理员权限点 {@link PermKeys#PROBLEM_EDIT_ANY}（编辑任意题目）。</p>
 *
 * <p><b>门禁（D11）</b>：{@code gates} 逐项给出达标与否；{@code autoSelectAvailable}
 * 为 P1 后续「自动选题」入口的开关依据（知识点覆盖率 &lt; 90% 时置 false）。</p>
 */
@Service
public class DataQualityService {

    /** 知识点覆盖率门禁阈值（方案 §5.3：≥ 90% 才能开自动选题）。 */
    public static final double THRESHOLD_KNOWLEDGE_COVERAGE = 0.90;
    /** 难度缺失率阈值（≤ 5%）。 */
    public static final double THRESHOLD_DIFFICULTY_MISSING = 0.05;
    /** 知识点孤立题上限（≤ 3 题）。 */
    public static final long THRESHOLD_ORPHAN = 3;
    /** 题解覆盖率阈值（≥ 30%）。 */
    public static final double THRESHOLD_SOLUTION_COVERAGE = 0.30;

    private final DataQualityMapper mapper;
    private final ProblemMapper problemMapper;

    public DataQualityService(DataQualityMapper mapper, ProblemMapper problemMapper) {
        this.mapper = mapper;
        this.problemMapper = problemMapper;
    }

    // ==================================================================
    // 看板
    // ==================================================================

    /** 数据健康总览。 */
    public DataQualityOverviewVO overview() {
        PermissionService.require(PermKeys.STATS_VIEW, "无权限查看数据健康看板");

        long total = mapper.countActiveProblems();
        long kCovered = mapper.countActiveWithKnowledge();
        long tCovered = mapper.countActiveWithTag();
        long diffMissing = mapper.countActiveDifficultyNull();
        long solCovered = mapper.countActiveWithSolution();
        String hintTable = mapper.problemHintTable();

        DataQualityOverviewVO vo = new DataQualityOverviewVO();
        vo.setTotalActiveProblems(total);

        vo.setKnowledgeTagTotal(mapper.countKnowledgeTags());
        vo.setKnowledgeTagRoots(mapper.countKnowledgeRoots());
        vo.setKnowledgePrerequisiteTotal(mapper.countPrerequisites());
        vo.setKnowledgeCovered(kCovered);
        vo.setKnowledgeCoverage(rate(kCovered, total));
        vo.setKnowledgeOrphan(total - kCovered);

        vo.setTagCovered(tCovered);
        vo.setTagCoverage(rate(tCovered, total));

        vo.setDifficultyMissing(diffMissing);
        vo.setDifficultyMissingRate(rate(diffMissing, total));
        vo.setDifficultyDistribution(mapper.difficultyDistribution());

        vo.setSolutionCovered(solCovered);
        vo.setSolutionCoverage(rate(solCovered, total));

        boolean hasHint = hintTable != null && !hintTable.isBlank();
        vo.setHintTableExists(hasHint);
        if (!hasHint) {
            vo.setHintCovered(null);
            vo.setHintCoverage(null);
        }

        List<QualityGateVO> gates = new ArrayList<>();
        boolean knowledgeOk = vo.getKnowledgeCoverage() >= THRESHOLD_KNOWLEDGE_COVERAGE;
        gates.add(gate("knowledge.coverage", "知识点覆盖率",
                "有 ≥1 个知识点的在用题 / 在用题总数",
                vo.getKnowledgeCoverage(), THRESHOLD_KNOWLEDGE_COVERAGE, knowledgeOk, true,
                knowledgeOk ? "达标，可开自动选题" : "覆盖率 < 90%：自动选题入口不可用，请先补知识点"));

        boolean diffOk = vo.getDifficultyMissingRate() <= THRESHOLD_DIFFICULTY_MISSING;
        gates.add(gate("difficulty.missing", "难度缺失率",
                "在用题 difficulty IS NULL 占比",
                vo.getDifficultyMissingRate(), THRESHOLD_DIFFICULTY_MISSING, diffOk, false,
                diffOk ? "达标" : "缺失率 > 5%，建议尽快补齐难度"));

        boolean orphanOk = vo.getKnowledgeOrphan() <= THRESHOLD_ORPHAN;
        gates.add(gate("knowledge.orphan", "知识点孤立题",
                "无知识点关联的在用题数",
                vo.getKnowledgeOrphan(), THRESHOLD_ORPHAN, orphanOk, false,
                orphanOk ? "达标" : "孤立题 > 3，自动选题命中率会偏低"));

        boolean solOk = vo.getSolutionCoverage() >= THRESHOLD_SOLUTION_COVERAGE;
        gates.add(gate("solution.coverage", "题解覆盖率",
                "有已发布题解的在用题 / 在用题总数",
                vo.getSolutionCoverage(), THRESHOLD_SOLUTION_COVERAGE, solOk, false,
                solOk ? "达标" : "覆盖率 < 30%，订正 / 题解记账将内容不足"));

        boolean hintOk = hasHint;
        gates.add(gate("hint.coverage", "提示覆盖率",
                "有 problem_hint 的在用题占比",
                hasHint ? 1d : 0d, 1d, hintOk, false,
                hintOk ? "达标" : "problem_hint 表尚未建立（P1 后续补），提示/阶梯功能暂无内容"));

        vo.setGates(gates);
        vo.setAutoSelectAvailable(knowledgeOk && diffOk);
        return vo;
    }

    /** 难度分布（1–10 + 未定级）。 */
    public List<DifficultyCountRow> difficultyDistribution() {
        PermissionService.require(PermKeys.STATS_VIEW, "无权限查看难度分布");
        return mapper.difficultyDistribution();
    }

    /**
     * 待重标清单（全部在用题）。不做机器换算，仅给出「建议难度」供人工复核。
     *
     * @param onlyChanged true 时只返回建议值与当前值不同的题
     */
    public List<RelevelCandidateVO> relevelCandidates(boolean onlyChanged) {
        PermissionService.require(PermKeys.STATS_VIEW, "无权限查看待重标清单");
        List<RelevelCandidateVO> out = new ArrayList<>();
        for (RelevelCandidateVO c : mapper.relevelCandidates()) {
            Integer cur = c.getCurrentDifficulty();
            Integer suggest = suggest(cur);
            c.setSuggestedDifficulty(suggest);
            boolean changed = suggest != null && !suggest.equals(cur);
            c.setChangeRequired(changed);
            if (cur == null) {
                c.setReason("未定级（NULL），建议按题面难度补 1–10");
            } else if (changed) {
                c.setReason("建议 " + cur + " → " + suggest + "（旧口径 → 洛谷 1–10 色阶）");
            } else {
                c.setReason("维持 " + cur);
            }
            if (!onlyChanged || changed) {
                out.add(c);
            }
        }
        return out;
    }

    /**
     * 批量重标难度（管理员）。
     *
     * @return 实际更新的题数
     */
    @Audit(action = "problem.relevel", targetType = "problem")
    @Transactional
    public int relevel(RelevelRequest req) {
        PermissionService.require(PermKeys.PROBLEM_EDIT_ANY, "仅管理员可批量重标难度");
        if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
            throw new IllegalArgumentException("items 不能为空");
        }
        int updated = 0;
        for (RelevelRequest.RelevelItem item : req.getItems()) {
            if (item == null || item.getProblemId() == null) {
                throw new IllegalArgumentException("problemId 不能为空");
            }
            Integer d = item.getDifficulty();
            if (d == null || d < 1 || d > 10) {
                throw new IllegalArgumentException("难度必须在 1–10 之间: problemId=" + item.getProblemId());
            }
            Problem p = problemMapper.selectById(item.getProblemId());
            if (p == null) {
                throw new ResourceNotFoundException("题目不存在: id=" + item.getProblemId());
            }
            if (d.equals(p.getDifficulty())) {
                continue;
            }
            p.setDifficulty(d);
            problemMapper.updateById(p);
            updated++;
        }
        return updated;
    }

    // ==================================================================
    // 内部
    // ==================================================================

    /**
     * 旧口径 → 洛谷 1–10 的建议映射（单调、不撞档、留扩展）。
     * 方案 §5.2：1→1, 2→2, 3→4, 4→5, 5→6, 7→9；其余维持。
     */
    private static Integer suggest(Integer cur) {
        if (cur == null) {
            return null;
        }
        return MAPPING.getOrDefault(cur, cur);
    }

    private static final Map<Integer, Integer> MAPPING = Map.of(
            3, 4,
            4, 5,
            5, 6,
            7, 9
    );

    private static QualityGateVO gate(String key, String label, String metric,
                                      double actual, double threshold, boolean pass,
                                      boolean blocking, String note) {
        QualityGateVO g = new QualityGateVO();
        g.setKey(key);
        g.setLabel(label);
        g.setMetric(metric);
        g.setActual(round4(actual));
        g.setThreshold(threshold);
        g.setPass(pass);
        g.setBlocking(blocking);
        g.setNote(note);
        return g;
    }

    private static double rate(long num, long den) {
        return den <= 0 ? 0d : round4((double) num / den);
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
