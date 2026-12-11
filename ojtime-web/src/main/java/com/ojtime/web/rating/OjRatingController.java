package com.ojtime.web.rating;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.rating.dto.OjRatingDetailVO;
import com.ojtime.web.rating.dto.OjRatingEntryVO;
import com.ojtime.web.rating.dto.UserViolationVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * OJ 积分接口（/api/rating）。榜单公开只读（SecurityConfig 已 permitAll）。
 */
@RestController
@RequestMapping("/api/rating")
public class OjRatingController {

    private final OjRatingService ojRatingService;

    public OjRatingController(OjRatingService ojRatingService) {
        this.ojRatingService = ojRatingService;
    }

    /**
     * GET /api/rating?limit=50&amp;clazzId=1
     *
     * <p>OJ 积分榜（单值）。clazzId 可选：不传 = 全站榜；传 = 班内榜并班内重新排名。</p>
     */
    @GetMapping
    public ApiResult<List<OjRatingEntryVO>> ranking(@RequestParam(defaultValue = "50") int limit,
                                                    @RequestParam(defaultValue = "0") int offset,
                                                    @RequestParam(required = false) Long clazzId) {
        return ApiResult.ok(ojRatingService.ranking(limit, offset, clazzId));
    }

    @GetMapping("/me/violations")
    public ApiResult<UserViolationVO> myViolations() {
        return ApiResult.ok(ojRatingService.myViolations());
    }

    /** GET /api/rating/users/{userId} 单用户构成明细。 */
    @GetMapping("/users/{userId}")
    public ApiResult<OjRatingDetailVO> detail(@PathVariable Long userId) {
        return ApiResult.ok(ojRatingService.detail(userId));
    }
}
