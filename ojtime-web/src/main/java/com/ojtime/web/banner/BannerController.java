package com.ojtime.web.banner;

import com.ojtime.web.banner.dto.BannerVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 横幅公开接口（阶段26）。
 *
 * <p>{@code GET /api/banners} 公开可读（SecurityConfig 已 permitAll）；
 * 只返回 enabled=true，按 sort asc、id asc。</p>
 */
@RestController
@RequestMapping("/api/banners")
public class BannerController {

    private final BannerService bannerService;

    public BannerController(BannerService bannerService) {
        this.bannerService = bannerService;
    }

    /** GET /api/banners 公开列表（仅启用，sort asc、id asc）。 */
    @GetMapping
    public ApiResult<List<BannerVO>> list() {
        return ApiResult.ok(bannerService.listEnabled());
    }
}
