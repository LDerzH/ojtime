package com.ojtime.web.ladder;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.ladder.dto.RecomputeResultVO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 天梯管理接口（/api/admin/ladder）。权限：owner/admin（{@code system.setting}）。
 */
@RestController
@RequestMapping("/api/admin/ladder")
public class AdminLadderController {

    private final RatingService ratingService;

    public AdminLadderController(RatingService ratingService) {
        this.ratingService = ratingService;
    }

    /** POST /api/admin/ladder/recompute 全量重算天梯（清空重建）。 */
    @PostMapping("/recompute")
    public ApiResult<RecomputeResultVO> recompute() {
        return ApiResult.ok(ratingService.recompute());
    }
}
