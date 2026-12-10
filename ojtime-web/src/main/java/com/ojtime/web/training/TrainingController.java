package com.ojtime.web.training;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.training.dto.TrainingCreateRequest;
import com.ojtime.web.training.dto.TrainingDetailVO;
import com.ojtime.web.training.dto.TrainingPageVO;
import com.ojtime.web.training.dto.TrainingUpdateRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 训练题单接口（阶段8：训练题单）。
 *
 * <p>全部接口需登录；读接口可见性（全体/创建者/班内成员）在 service 层判定，
 * 写接口仅教师/管理员，学生调用返回 403。</p>
 */
@RestController
@RequestMapping("/api/training")
public class TrainingController {

    private final TrainingService trainingService;

    public TrainingController(TrainingService trainingService) {
        this.trainingService = trainingService;
    }

    /**
     * GET /api/training 题单分页列表。
     */
    @GetMapping
    public ApiResult<TrainingPageVO> list(@RequestParam(defaultValue = "1") long page,
                                          @RequestParam(defaultValue = "20") long size,
                                          @RequestParam(required = false) String keyword) {
        return ApiResult.ok(trainingService.list(page, size, keyword));
    }

    /**
     * POST /api/training 创建题单（教师/管理员）。
     */
    @PostMapping
    public ApiResult<TrainingDetailVO> create(@RequestBody TrainingCreateRequest req) {
        return ApiResult.ok(trainingService.create(req));
    }

    /**
     * GET /api/training/{id} 题单详情（含有序题目列表 + 完成情况）。
     */
    @GetMapping("/{id}")
    public ApiResult<TrainingDetailVO> getDetail(@PathVariable Long id) {
        return ApiResult.ok(trainingService.getDetail(id));
    }

    /**
     * PUT /api/training/{id} 更新题单（教师仅自己的题单，管理员任意）。
     */
    @PutMapping("/{id}")
    public ApiResult<TrainingDetailVO> update(@PathVariable Long id, @RequestBody TrainingUpdateRequest req) {
        return ApiResult.ok(trainingService.update(id, req));
    }

    /**
     * DELETE /api/training/{id} 软删除题单。
     */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        trainingService.delete(id);
        return ApiResult.ok(null);
    }
}
