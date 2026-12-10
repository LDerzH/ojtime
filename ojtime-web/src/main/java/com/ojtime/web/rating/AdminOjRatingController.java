package com.ojtime.web.rating;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.rating.dto.RecomputeResultVO;
import com.ojtime.web.rating.dto.UserViolationVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * OJ 积分管理接口（/api/admin/rating）。权限：{@code system.setting}（owner/admin）。
 */
@RestController
@RequestMapping("/api/admin/rating")
public class AdminOjRatingController {

    private final OjRatingService ojRatingService;
    private final OjRatingSettings ojRatingSettings;

    public AdminOjRatingController(OjRatingService ojRatingService, OjRatingSettings ojRatingSettings) {
        this.ojRatingService = ojRatingService;
        this.ojRatingSettings = ojRatingSettings;
    }

    /** POST /api/admin/rating/recompute 全量重算。 */
    @PostMapping("/recompute")
    public ApiResult<RecomputeResultVO> recompute() {
        return ApiResult.ok(ojRatingService.recompute());
    }

    /** GET /api/admin/rating/users/{userId}/violations 单用户每条违规的当前扣分（只读，system.setting）。 */
    @GetMapping("/users/{userId}/violations")
    public ApiResult<UserViolationVO> userViolations(@PathVariable Long userId) {
        return ApiResult.ok(ojRatingService.userViolations(userId));
    }

    /** GET /api/admin/rating/settings 读取全部参数。 */
    @GetMapping("/settings")
    public ApiResult<Map<String, String>> settings() {
        return ApiResult.ok(ojRatingSettings.readAll());
    }

    /** PUT /api/admin/rating/settings 保存参数。 */
    @PutMapping("/settings")
    public ApiResult<Map<String, String>> updateSettings(@RequestBody Map<String, String> updates) {
        return ApiResult.ok(ojRatingSettings.update(updates));
    }
}
