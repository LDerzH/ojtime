package com.ojtime.web.stats;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.stats.dto.ClazzOverviewVO;
import com.ojtime.web.stats.dto.StudentStatsVO;
import com.ojtime.web.stats.dto.TrainingMatrixVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 进度看板接口（教师端学生进度）。
 *
 * <p>全部需登录（不在 SecurityConfig 白名单内），并在 service 层校验权限点
 * {@code stats.view} 与班级可见范围。学生调用返回 403。</p>
 */
@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    /**
     * GET /api/stats/clazz/{clazzId}/overview 班级学生进度概览。
     */
    @GetMapping("/clazz/{clazzId}/overview")
    public ApiResult<List<ClazzOverviewVO>> clazzOverview(@PathVariable Long clazzId) {
        return ApiResult.ok(statsService.clazzOverview(clazzId));
    }

    /**
     * GET /api/stats/clazz/{clazzId}/training/{trainingId} 训练完成矩阵。
     */
    @GetMapping("/clazz/{clazzId}/training/{trainingId}")
    public ApiResult<TrainingMatrixVO> trainingMatrix(@PathVariable Long clazzId,
                                                      @PathVariable Long trainingId) {
        return ApiResult.ok(statsService.trainingMatrix(clazzId, trainingId));
    }

    /**
     * GET /api/stats/student/{userId} 单个学生详情（近期提交 / 已 AC / 卡点）。
     */
    @GetMapping("/student/{userId}")
    public ApiResult<StudentStatsVO> studentStats(@PathVariable Long userId) {
        return ApiResult.ok(statsService.studentStats(userId));
    }
}
