package com.ojtime.web.admin;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 171 管理端系统操作接口（挂在 {@code /api/admin/**}，URL 级需「任意管理类权限点」）。
 *
 * <p>本接口仅一个动作：一键重启评测服务。内部再显式校验<b>仅站点所有者</b>
 * （{@link SystemRestartService}），非 Owner 返回 403。</p>
 */
@RestController
@RequestMapping("/api/admin/system")
public class AdminSystemController {

    private final SystemRestartService restartService;

    public AdminSystemController(SystemRestartService restartService) {
        this.restartService = restartService;
    }

    /** POST /api/admin/system/restart —— 一键重启评测服务（仅站点所有者）。 */
    @PostMapping("/restart")
    public ApiResult<Map<String, Object>> restart() {
        return ApiResult.ok(restartService.restart());
    }
}
