package com.ojtime.web.message;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.message.dto.AdminPmPageVO;
import com.ojtime.web.message.dto.AdminThreadPageVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 私信管理接口（阶段99）。
 *
 * <p>挂在 {@code /api/admin/**} 下：SecurityConfig 已限制为「已登录 + 任意管理类权限点」；
 * 读接口与写接口内部再校验管理员专属权限点（{@code pm.view} / {@code pm.delete} / {@code pm.restore}），
 * 由 {@link PmAdminService} 统一负责。</p>
 */
@RestController
@RequestMapping("/api/admin/pm")
public class AdminPmController {

    private final PmAdminService pmAdminService;

    public AdminPmController(PmAdminService pmAdminService) {
        this.pmAdminService = pmAdminService;
    }

    /** GET /api/admin/pm/threads 全部会话（分页；可选 userId 过滤）。需 pm.view。 */
    @GetMapping("/threads")
    public ApiResult<AdminThreadPageVO> threads(@RequestParam(required = false) Long userId,
                                                @RequestParam(defaultValue = "1") long page,
                                                @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(pmAdminService.threads(userId, page, size));
    }

    /** GET /api/admin/pm/with/{a}/{b} 任意两人对话（分页；includeDeleted=true 含已删）。需 pm.view。 */
    @GetMapping("/with/{a}/{b}")
    public ApiResult<AdminPmPageVO> with(@PathVariable Long a,
                                         @PathVariable Long b,
                                         @RequestParam(defaultValue = "false") boolean includeDeleted,
                                         @RequestParam(defaultValue = "1") long page,
                                         @RequestParam(defaultValue = "50") long size) {
        return ApiResult.ok(pmAdminService.with(a, b, includeDeleted, page, size));
    }

    /** DELETE /api/admin/pm/{id} 软删私信。需 pm.delete。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        pmAdminService.softDelete(id);
        return ApiResult.ok(null);
    }

    /** POST /api/admin/pm/{id}/restore 恢复私信。需 pm.restore。 */
    @PostMapping("/{id}/restore")
    public ApiResult<Void> restore(@PathVariable Long id) {
        pmAdminService.restore(id);
        return ApiResult.ok(null);
    }

    /** GET /api/admin/pm/recycle 回收站（仅已软删私信，分页）。需 pm.view。 */
    @GetMapping("/recycle")
    public ApiResult<AdminPmPageVO> recycle(@RequestParam(defaultValue = "1") long page,
                                            @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(pmAdminService.recycle(page, size));
    }
}
