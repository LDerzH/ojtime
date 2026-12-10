package com.ojtime.web.link;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.link.dto.FriendLinkVO;
import com.ojtime.web.link.dto.LinkUpsertRequest;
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
 * 友情链接管理接口（阶段28）。
 *
 * <p>挂在 {@code /api/admin/links} 下；SecurityConfig 保证教师/管理员可进入，
 * 具体操作再在 {@link LinkService} 内校验权限点 {@code link.manage}（管理员起）。</p>
 */
@RestController
@RequestMapping("/api/admin/links")
public class AdminLinkController {

    private final LinkService linkService;

    public AdminLinkController(LinkService linkService) {
        this.linkService = linkService;
    }

    /** GET /api/admin/links 全量列表（含未启用，sort asc、id asc）。 */
    @GetMapping
    public ApiResult<List<FriendLinkVO>> list() {
        return ApiResult.ok(linkService.adminList());
    }

    /** POST /api/admin/links 创建友链（link.manage）。 */
    @PostMapping
    public ApiResult<FriendLinkVO> create(@RequestBody LinkUpsertRequest req) {
        return ApiResult.ok(linkService.create(req));
    }

    /** PUT /api/admin/links/{id} 更新友链（link.manage）。 */
    @PutMapping("/{id}")
    public ApiResult<FriendLinkVO> update(@PathVariable Long id, @RequestBody LinkUpsertRequest req) {
        return ApiResult.ok(linkService.update(id, req));
    }

    /** DELETE /api/admin/links/{id} 删除友链（link.manage）。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        linkService.delete(id);
        return ApiResult.ok(null);
    }
}
