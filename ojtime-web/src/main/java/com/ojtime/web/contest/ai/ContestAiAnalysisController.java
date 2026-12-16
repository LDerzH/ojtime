package com.ojtime.web.contest.ai;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.contest.ai.dto.ContestAiAnalysisDetailVO;
import com.ojtime.web.contest.ai.dto.ContestAiAnalysisGenerateRequest;
import com.ojtime.web.contest.ai.dto.ContestAiAnalysisListItemVO;
import com.ojtime.web.contest.ai.dto.ContestAiAnalysisTaskVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 比赛 AI 分析接口（/api/contests/{id}/ai-analysis）。
 *
 * <p>权限：教师及以上（需 contest.ranking.staff 权限或比赛 owner）。</p>
 */
@RestController
@RequestMapping("/api/contests")
public class ContestAiAnalysisController {

    private final ContestAiAnalysisService service;

    public ContestAiAnalysisController(ContestAiAnalysisService service) {
        this.service = service;
    }

    /**
     * GET /api/contests/{id}/ai-analysis 获取分析列表（按榜单排名排序）。
     *
     * @param id       比赛ID
     * @param classId  班级筛选（可选）
     * @param userId   学生筛选（可选）
     */
    @GetMapping("/{id}/ai-analysis")
    public ApiResult<List<ContestAiAnalysisListItemVO>> list(
            @PathVariable Long id,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) Long userId) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.getAnalysisList(id, cu.id(), classId, userId));
    }

    /**
     * POST /api/contests/{id}/ai-analysis/generate 批量生成分析。
     *
     * @param id  比赛ID
     * @param req 生成请求（userIds + forceRegenerate）
     * @return 成功生成的学生ID列表
     */
    @PostMapping("/{id}/ai-analysis/generate")
    public ApiResult<ContestAiAnalysisTaskVO> generate(
            @PathVariable Long id,
            @RequestBody ContestAiAnalysisGenerateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.startAnalysis(id, cu.id(), req));
    }

    /** 查询后台生成任务的进度。 */
    @GetMapping("/{id}/ai-analysis/tasks/{taskId}")
    public ApiResult<ContestAiAnalysisTaskVO> task(
            @PathVariable Long id,
            @PathVariable String taskId) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.getAnalysisTask(id, cu.id(), taskId));
    }

    /**
     * GET /api/contests/{id}/ai-analysis/{userId} 获取单个学生的详细分析。
     *
     * @param id     比赛ID
     * @param userId 学生用户ID
     */
    @GetMapping("/{id}/ai-analysis/{userId}")
    public ApiResult<ContestAiAnalysisDetailVO> detail(
            @PathVariable Long id,
            @PathVariable Long userId) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.getDetail(id, cu.id(), userId));
    }
}
