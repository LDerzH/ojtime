package com.ojtime.web.ladder;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.ladder.dto.RecomputeResultVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 天梯管理查询与积分重算。各操作在服务层校验相应权限。 */
@RestController
@RequestMapping("/api/admin/ladder")
public class AdminLadderController {

    private final RatingService ratingService;

    private final AdminDuelLadderService duels;

    public AdminLadderController(RatingService ratingService, AdminDuelLadderService duels) {
        this.ratingService = ratingService;
        this.duels = duels;
    }

    @GetMapping("/players")
    public ApiResult<AdminDuelLadderService.PlayerPage> players(
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "all") String placement,
            @RequestParam(defaultValue = "1") int page) {
        return ApiResult.ok(duels.players(search, placement, page));
    }

    @GetMapping("/matches")
    public ApiResult<AdminDuelLadderService.Page<AdminDuelLadderService.Battle>> matches(
            @RequestParam(required = false) Long userId,
            @RequestParam(defaultValue = "1") int page) {
        return ApiResult.ok(duels.matches(userId, page));
    }

    /** POST /api/admin/ladder/recompute 全量重算天梯（清空重建）。 */
    @PostMapping("/recompute")
    public ApiResult<RecomputeResultVO> recompute() {
        return ApiResult.ok(ratingService.recompute());
    }
}
