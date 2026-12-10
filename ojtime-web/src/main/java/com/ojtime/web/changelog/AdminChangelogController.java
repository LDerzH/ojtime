package com.ojtime.web.changelog;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.changelog.dto.ChangelogUpsertRequest;
import com.ojtime.web.changelog.dto.ChangelogVO;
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
 * 更新日志管理接口。
 *
 * <p>挂在 {@code /api/admin/changelogs} 下；SecurityConfig 保证至少教师/管理员可进入，
 * 具体操作再在 {@link ChangelogService} 内校验权限点 {@code system.changelog}（管理员起）。</p>
 */
@RestController
@RequestMapping("/api/admin/changelogs")
public class AdminChangelogController {

    private final ChangelogService changelogService;

    public AdminChangelogController(ChangelogService changelogService) {
        this.changelogService = changelogService;
    }

    /** GET /api/admin/changelogs 全量列表（按 releasedAt DESC、id DESC）。 */
    @GetMapping
    public ApiResult<List<ChangelogVO>> list() {
        return ApiResult.ok(changelogService.listAll());
    }

    /** POST /api/admin/changelogs 创建（system.changelog）。 */
    @PostMapping
    public ApiResult<ChangelogVO> create(@RequestBody ChangelogUpsertRequest req) {
        return ApiResult.ok(changelogService.create(req));
    }

    /** PUT /api/admin/changelogs/{id} 更新（system.changelog）。 */
    @PutMapping("/{id}")
    public ApiResult<ChangelogVO> update(@PathVariable Long id, @RequestBody ChangelogUpsertRequest req) {
        return ApiResult.ok(changelogService.update(id, req));
    }

    /** DELETE /api/admin/changelogs/{id} 删除（system.changelog）。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        changelogService.delete(id);
        return ApiResult.ok(null);
    }
}
