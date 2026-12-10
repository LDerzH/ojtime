package com.ojtime.web.admin;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理端示例受保护接口（阶段3：仅用于验证权限）。
 *
 * <p>访问权限：{@code /api/admin/**} 的 URL 级闸门要求「持有任意管理类权限点」
 * （见 SecurityConfig）；本接口内部再显式校验 {@link PermissionService#requireAnyManagement()}，
 * 保证不依赖单一层保护（无裸接口）。</p>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    /**
     * GET /api/admin/ping —— 权限验证探针。
     */
    @GetMapping("/ping")
    public ApiResult<Map<String, Object>> ping() {
        CurrentUser cu = PermissionService.requireAnyManagement();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("pong", true);
        data.put("username", cu.username());
        data.put("permission", cu.permission());
        return ApiResult.ok(data);
    }
}
