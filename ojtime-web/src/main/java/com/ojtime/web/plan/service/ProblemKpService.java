package com.ojtime.web.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.plan.dto.DifficultyConvertRequest;
import com.ojtime.web.plan.dto.DifficultyConvertVO;
import com.ojtime.web.plan.dto.ProblemKpBatchRequest;
import com.ojtime.web.plan.dto.ProblemKpUpsertRequest;
import com.ojtime.web.plan.dto.ProblemKpVO;
import com.ojtime.web.plan.entity.Kp;
import com.ojtime.web.plan.entity.ProblemKp;
import com.ojtime.web.plan.enums.KpLevel;
import com.ojtime.web.plan.mapper.KpMapper;
import com.ojtime.web.plan.mapper.ProblemKpMapper;
import com.ojtime.web.plan.setting.PlanSettings;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 题目标注服务 —— B2（/api/admin/problems/{id}/kp 与 /api/admin/problems/kp/**）。
 *
 * <p>权限：全部走 {@code plan.label.manage}（站长口径：标签导入 + 题目标注同一权限点）。</p>
 * <p>写入一律 upsert（{@code uq_problem_kp_problem} 一题一点）；批量接口单事务、
 * 全量校验通过才写，报错时返回第一条问题题号。</p>
 */
@Service
public class ProblemKpService {

    private final ProblemKpMapper problemKpMapper;
    private final KpMapper kpMapper;
    private final ProblemMapper problemMapper;
    private final PlanSettings planSettings;

    public ProblemKpService(ProblemKpMapper problemKpMapper,
                            KpMapper kpMapper,
                            ProblemMapper problemMapper,
                            PlanSettings planSettings) {
        this.problemKpMapper = problemKpMapper;
        this.kpMapper = kpMapper;
        this.problemMapper = problemMapper;
        this.planSettings = planSettings;
    }

    // ================================================================
    // 单题
    // ================================================================

    /** 设置/覆盖某题的知识点 + 档位。 */
    @Audit(action = "plan.problem.kp.set", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemKpVO set(Long problemId, ProblemKpUpsertRequest req) {
        PermissionService.require(PermKeys.PLAN_LABEL_MANAGE, "仅教练/管理员可标注题目");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        Problem p = requireProblem(problemId);
        Kp kp = requireKp(req.getKpId());
        String level = requireLevel(req.getLevel());
        problemKpMapper.upsertLabel(problemId, kp.getId(), level);
        return get(problemId);
    }

    /** 取消某题标注。 */
    @Audit(action = "plan.problem.kp.remove", targetType = "problem", idArg = 0)
    @Transactional
    public void remove(Long problemId) {
        PermissionService.require(PermKeys.PLAN_LABEL_MANAGE, "仅教练/管理员可标注题目");
        requireProblem(problemId);
        problemKpMapper.deleteByProblem(problemId);
    }

    /** 查某题标注（读：label.manage 或 kp.manage 或 board.view）。 */
    public ProblemKpVO get(Long problemId) {
        PermissionService.requireAny(PermKeys.PLAN_LABEL_MANAGE, PermKeys.PLAN_KP_MANAGE,
                PermKeys.PLAN_BOARD_VIEW);
        Problem p = requireProblem(problemId);
        ProblemKpVO vo = new ProblemKpVO();
        vo.setProblemId(p.getId());
        vo.setPid(p.getPid());
        vo.setTitle(p.getTitle());
        vo.setDifficulty(p.getDifficulty());
        ProblemKp pk = problemKpMapper.selectOne(new LambdaQueryWrapper<ProblemKp>()
                .eq(ProblemKp::getProblemId, problemId));
        if (pk != null) {
            vo.setKpId(pk.getKpId());
            vo.setLevel(pk.getLevel());
            vo.setUpdatedAt(pk.getUpdatedAt());
            Kp kp = kpMapper.selectById(pk.getKpId());
            vo.setKpName(kp == null ? null : kp.getName());
        }
        return vo;
    }

    // ================================================================
    // 批量
    // ================================================================

    /** 批量标注（单事务、全成功或全回滚）。 */
    @Audit(action = "plan.problem.kp.batch", targetType = "problem")
    @Transactional
    public Map<String, Object> batch(ProblemKpBatchRequest req) {
        PermissionService.require(PermKeys.PLAN_LABEL_MANAGE, "仅教练/管理员可标注题目");
        if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
            throw new IllegalArgumentException("items 不能为空");
        }
        // 先全量校验（题目存在 / kp 存在 / level 合法），一条不合法整体拒绝
        Map<Long, Problem> problems = new HashMap<>();
        Map<Long, Kp> kps = new HashMap<>();
        for (ProblemKpBatchRequest.Item it : req.getItems()) {
            if (it == null || it.getProblemId() == null) {
                throw new IllegalArgumentException("items 中存在缺少 problemId 的行");
            }
            problems.computeIfAbsent(it.getProblemId(), this::requireProblem);
            requireKpInto(kps, it.getKpId());
            requireLevel(it.getLevel());
        }
        int written = 0;
        for (ProblemKpBatchRequest.Item it : req.getItems()) {
            problemKpMapper.upsertLabel(it.getProblemId(), it.getKpId(), it.getLevel());
            written++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("requested", req.getItems().size());
        out.put("written", written);
        return out;
    }

    // ================================================================
    // 查询列表
    // ================================================================

    /** 标注列表（按 kp / 档位 / 关键字过滤；unlabeled=true 时列未标注题）。 */
    public Map<String, Object> list(Long kpId, String level, String keyword, Boolean unlabeled,
                                    Integer page, Integer size) {
        PermissionService.requireAny(PermKeys.PLAN_LABEL_MANAGE, PermKeys.PLAN_KP_MANAGE,
                PermKeys.PLAN_BOARD_VIEW);
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 20 : Math.min(size, 200);
        int offset = (p - 1) * s;
        String kw = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();
        if (level != null && !level.isEmpty() && !KpLevel.isValid(level)) {
            throw new IllegalArgumentException("level 只能是 basic 或 adv");
        }

        List<ProblemKpVO> rows;
        long total;
        if (Boolean.TRUE.equals(unlabeled)) {
            rows = problemKpMapper.listUnlabeled(kw, s, offset);
            total = problemKpMapper.countUnlabeled(kw);
        } else {
            rows = problemKpMapper.listLabeled(kpId, level, kw, s, offset);
            total = problemKpMapper.countLabeled(kpId, level, kw);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("page", p);
        out.put("size", s);
        out.put("total", total);
        out.put("rows", rows);
        return out;
    }

    // ================================================================
    // 按难度批量重算档位
    // ================================================================

    /** 预览（dryRun）：只读，不写库、不记审计。 */
    public DifficultyConvertVO previewConvert(DifficultyConvertRequest req) {
        return convert(req, true);
    }

    /** 落库：单事务 + 审计。 */
    @Audit(action = "plan.problem.kp.convert-difficulty", targetType = "problem")
    @Transactional
    public DifficultyConvertVO applyConvert(DifficultyConvertRequest req) {
        return convert(req, false);
    }

    /**
     * 已标注题按 {@code difficulty ≤ threshold → basic，否则 adv} 重算档位。
     * {@code difficulty IS NULL} 的题跳过（列入 skippedNull 计数，不写库）。
     */
    private DifficultyConvertVO convert(DifficultyConvertRequest req, boolean dryRun) {
        PermissionService.require(PermKeys.PLAN_LABEL_MANAGE, "仅教练/管理员可标注题目");
        DifficultyConvertRequest r = req == null ? new DifficultyConvertRequest() : req;
        int threshold = r.getThreshold() != null ? r.getThreshold() : planSettings.convertAdvMinDifficulty();
        if (threshold < 0 || threshold > 9) {
            throw new IllegalArgumentException("难度阈值必须在 0~9 之间：" + threshold);
        }

        Set<Long> deletedProblemIds = new HashSet<>();
        for (Problem p : problemMapper.selectList(new LambdaQueryWrapper<Problem>().eq(Problem::getDeleted, true))) {
            deletedProblemIds.add(p.getId());
        }

        DifficultyConvertVO vo = new DifficultyConvertVO();
        vo.setDryRun(dryRun);
        vo.setThreshold(threshold);

        List<ProblemKpVO> labeled = problemKpMapper.listAllLabeled();
        vo.setScanned(labeled.size());
        List<DifficultyConvertVO.Row> changes = new ArrayList<>();
        for (ProblemKpVO row : labeled) {
            if (deletedProblemIds.contains(row.getProblemId())) {
                vo.setSkippedDeleted(vo.getSkippedDeleted() + 1);
                continue;
            }
            if (row.getDifficulty() == null) {
                vo.setSkippedNull(vo.getSkippedNull() + 1);
                continue;
            }
            String target = row.getDifficulty() <= threshold ? KpLevel.BASIC : KpLevel.ADV;
            if (!target.equals(row.getLevel())) {
                DifficultyConvertVO.Row c = new DifficultyConvertVO.Row();
                c.setProblemId(row.getProblemId());
                c.setKpId(row.getKpId());
                c.setPid(row.getPid());
                c.setTitle(row.getTitle());
                c.setDifficulty(row.getDifficulty());
                c.setFromLevel(row.getLevel());
                c.setToLevel(target);
                changes.add(c);
            }
        }
        vo.setChanged(changes.size());
        vo.setRows(changes);
        if (!dryRun) {
            for (DifficultyConvertVO.Row c : changes) {
                problemKpMapper.upsertLabel(c.getProblemId(), c.getKpId(), c.getToLevel());
            }
            vo.setUpdated(changes.size());
        }
        return vo;
    }

    // ================================================================
    // 校验工具
    // ================================================================

    private Problem requireProblem(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("题目 id 不能为空");
        }
        Problem p = problemMapper.selectById(id);
        if (p == null) {
            throw new IllegalArgumentException("题目不存在：" + id);
        }
        if (Boolean.TRUE.equals(p.getDeleted())) {
            throw new IllegalArgumentException("题目已删除：" + (p.getPid() == null ? id : p.getPid()));
        }
        return p;
    }

    private Kp requireKp(Long kpId) {
        if (kpId == null) {
            throw new IllegalArgumentException("kpId 不能为空");
        }
        Kp kp = kpMapper.selectById(kpId);
        if (kp == null || Boolean.TRUE.equals(kp.getDeleted())) {
            throw new IllegalArgumentException("知识点不存在或已删除：" + kpId);
        }
        return kp;
    }

    private void requireKpInto(Map<Long, Kp> cache, Long kpId) {
        if (kpId == null) {
            throw new IllegalArgumentException("kpId 不能为空");
        }
        if (!cache.containsKey(kpId)) {
            cache.put(kpId, requireKp(kpId));
        }
    }

    private String requireLevel(String level) {
        if (!KpLevel.isValid(level)) {
            throw new IllegalArgumentException("level 只能是 basic 或 adv");
        }
        return level;
    }
}
