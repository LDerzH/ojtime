package com.ojtime.web.tool;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.tool.dto.SiteToolUpsertRequest;
import com.ojtime.web.tool.dto.SiteToolVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 站点工具接口。
 *
 * <p>公开：{@code GET /api/tools}（仅启用，首页右侧栏用）。</p>
 *
 * <p>管理（{@code tool.manage}，走 {@code /api/admin/**} 鉴权）：</p>
 * <ul>
 *   <li>{@code GET /api/admin/tools}</li>
 *   <li>{@code POST /api/admin/tools}</li>
 *   <li>{@code PUT /api/admin/tools/{id}}</li>
 *   <li>{@code DELETE /api/admin/tools/{id}}</li>
 * </ul>
 */
@RestController
public class SiteToolController {

    private final SiteToolService service;

    public SiteToolController(SiteToolService service) {
        this.service = service;
    }

    /** 公开列表（仅启用）。 */
    @GetMapping("/api/tools")
    public ApiResult<List<SiteToolVO>> list() {
        return ApiResult.ok(service.listEnabled());
    }

    /** 管理列表（全部）。 */
    @GetMapping("/api/admin/tools")
    public ApiResult<List<SiteToolVO>> adminList() {
        return ApiResult.ok(service.adminList());
    }

    /** 新建。 */
    @PostMapping("/api/admin/tools")
    public ApiResult<SiteToolVO> create(@RequestBody SiteToolUpsertRequest req) {
        return ApiResult.ok(service.create(req));
    }

    /** 更新。 */
    @PutMapping("/api/admin/tools/{id}")
    public ApiResult<SiteToolVO> update(@PathVariable Long id,
                                        @RequestBody SiteToolUpsertRequest req) {
        return ApiResult.ok(service.update(id, req));
    }

    /** 删除。 */
    @DeleteMapping("/api/admin/tools/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok(null);
    }
}
