package com.ojtime.web.ladder;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.ladder.dto.LadderMeVO;
import com.ojtime.web.ladder.dto.LadderVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 天梯接口（/api/ladder）。
 *
 * <p>榜单公开可读（与「排行榜」一致）；「我的天梯」需登录。</p>
 */
@RestController
@RequestMapping("/api/ladder")
public class LadderController {

    private final RatingService ratingService;

    public LadderController(RatingService ratingService) {
        this.ratingService = ratingService;
    }

    /** GET /api/ladder 天梯榜（分页）。 */
    @GetMapping
    public ApiResult<LadderVO> list(@RequestParam(defaultValue = "1") long page,
                                    @RequestParam(defaultValue = "50") long size) {
        return ApiResult.ok(ratingService.ladder(page, size));
    }

    /** GET /api/ladder/me 我的天梯分 + 涨跌明细（需登录）。 */
    @GetMapping("/me")
    public ApiResult<LadderMeVO> me() {
        return ApiResult.ok(ratingService.me());
    }
}
