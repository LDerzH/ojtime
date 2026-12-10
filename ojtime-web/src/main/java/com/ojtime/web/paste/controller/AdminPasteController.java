package com.ojtime.web.paste.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.paste.dto.AdminPasteBatchDeleteRequest;
import com.ojtime.web.paste.dto.AdminPasteDetailVO;
import com.ojtime.web.paste.dto.AdminPastePageVO;
import com.ojtime.web.paste.dto.AdminPasteStatsVO;
import com.ojtime.web.paste.dto.AdminPasteUpdateRequest;
import com.ojtime.web.paste.service.AdminPasteService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 云剪贴板后台管理接口（157，管理员专属）。
 *
 * <p>挂在 {@code /api/admin/pastes} 下：SecurityConfig 已限制为「已登录 + 任意管理类
 * 权限点」；各方法内部再由 {@link AdminPasteService} 校验管理员专属权限点
 * {@code paste.manage}。管理员可看任意条目（含 private）、编辑、物理删除。</p>
 *
 * <ul>
 *   <li>{@code GET    /api/admin/pastes}                 分页列表（keyword / visibility）</li>
 *   <li>{@code GET    /api/admin/pastes/stats}           统计概览</li>
 *   <li>{@code GET    /api/admin/pastes/{id}}            详情（含全文）</li>
 *   <li>{@code PUT    /api/admin/pastes/{id}}            编辑 title/content/visibility</li>
 *   <li>{@code DELETE /api/admin/pastes/{id}}            物理删除</li>
 *   <li>{@code POST   /api/admin/pastes/batch-delete}    批量物理删除</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/pastes")
public class AdminPasteController {

    private final AdminPasteService service;

    public AdminPasteController(AdminPasteService service) {
        this.service = service;
    }

    /** 分页列表。 */
    @GetMapping
    public ApiResult<AdminPastePageVO> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String visibility,
                                            @RequestParam(value = "page", defaultValue = "1") long page,
                                            @RequestParam(value = "size", defaultValue = "20") long size) {
        return ApiResult.ok(service.page(keyword, visibility, page, size));
    }

    /** 统计概览。 */
    @GetMapping("/stats")
    public ApiResult<AdminPasteStatsVO> stats() {
        return ApiResult.ok(service.stats());
    }

    /** 详情（含全文）。 */
    @GetMapping("/{id}")
    public ApiResult<AdminPasteDetailVO> detail(@PathVariable Long id) {
        return ApiResult.ok(service.detail(id));
    }

    /** 编辑。 */
    @PutMapping("/{id}")
    public ApiResult<AdminPasteDetailVO> update(@PathVariable Long id,
                                                @RequestBody AdminPasteUpdateRequest req) {
        return ApiResult.ok(service.update(id, req));
    }

    /** 物理删除。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok(null);
    }

    /** 批量物理删除（上限 200 个）。 */
    @PostMapping("/batch-delete")
    public ApiResult<Integer> batchDelete(@RequestBody AdminPasteBatchDeleteRequest req) {
        return ApiResult.ok(service.batchDelete(req));
    }
}
