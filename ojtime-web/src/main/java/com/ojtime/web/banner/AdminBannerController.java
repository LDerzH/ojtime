package com.ojtime.web.banner;

import com.ojtime.web.banner.dto.BannerUpsertRequest;
import com.ojtime.web.banner.dto.BannerVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 横幅管理接口（阶段26）。
 *
 * <p>挂在 {@code /api/admin/banners} 下；SecurityConfig 保证教师/管理员可进入，
 * 具体操作再在 {@link BannerService} 内校验权限点 {@code banner.manage}（teacher 起）。</p>
 */
@RestController
@RequestMapping("/api/admin/banners")
public class AdminBannerController {

    private final BannerService bannerService;

    public AdminBannerController(BannerService bannerService) {
        this.bannerService = bannerService;
    }

    /** GET /api/admin/banners 全量列表（含未启用，sort asc、id asc）。 */
    @GetMapping
    public ApiResult<List<BannerVO>> list() {
        return ApiResult.ok(bannerService.adminList());
    }

    /** POST /api/admin/banners 创建横幅（banner.manage）。 */
    @PostMapping
    public ApiResult<BannerVO> create(@RequestBody BannerUpsertRequest req) {
        return ApiResult.ok(bannerService.create(req));
    }

    /** PUT /api/admin/banners/{id} 更新横幅（banner.manage）。 */
    @PutMapping("/{id}")
    public ApiResult<BannerVO> update(@PathVariable Long id, @RequestBody BannerUpsertRequest req) {
        return ApiResult.ok(bannerService.update(id, req));
    }

    /** DELETE /api/admin/banners/{id} 删除横幅（banner.manage）。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        bannerService.delete(id);
        return ApiResult.ok(null);
    }
}
