package com.ojtime.web.ratelimit;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.ratelimit.dto.RateLimitStatsVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 限流管理接口（阶段 142「限流联动」）。
 *
 * <p>挂 {@code /api/admin/**} 下：URL 级闸门 = 已登录 + 任意管理类权限点；
 * 各方法内部再校验管理员专属权限点 {@link PermKeys#SENSITIVE_MANAGE}（{@code system.sensitive}），
 * 与敏感词管理页同一权限，便于在「敏感词管理 → 限流」Tab 中配置。</p>
 */
@RestController
@RequestMapping("/api/admin/rate")
public class AdminRateLimitController {

    private final RateLimitSettings settings;
    private final RateLimitService service;

    public AdminRateLimitController(RateLimitSettings settings, RateLimitService service) {
        this.settings = settings;
        this.service = service;
    }

    /** GET /api/admin/rate/settings 读取限流配置。 */
    @GetMapping("/settings")
    public ApiResult<Map<String, String>> getSettings() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看限流策略");
        return ApiResult.ok(settings.readAll());
    }

    /** PUT /api/admin/rate/settings 保存限流配置。 */
    @PutMapping("/settings")
    public ApiResult<Map<String, String>> updateSettings(@RequestBody Map<String, String> updates) {
        return ApiResult.ok(settings.update(updates));
    }

    /** GET /api/admin/rate/stats 运行态统计（当前冷却用户数 / 窗口键数）。 */
    @GetMapping("/stats")
    public ApiResult<RateLimitStatsVO> stats() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看限流统计");
        return ApiResult.ok(service.stats());
    }

    /** GET /api/admin/rate/sensitive 当前处于敏感词冷却的用户（uid → 剩余秒数）。 */
    @GetMapping("/sensitive")
    public ApiResult<Map<Long, Long>> listSensitive() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看限流状态");
        return ApiResult.ok(service.listSensitive());
    }

    /** POST /api/admin/rate/sensitive/{uid}/clear 解除某用户的敏感词冷却。 */
    @PostMapping("/sensitive/{uid}/clear")
    public ApiResult<Map<String, Object>> clearSensitive(@PathVariable Long uid) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限解除限流");
        long remain = service.clearSensitive(uid);
        Map<String, Object> res = new java.util.LinkedHashMap<>();
        res.put("userId", uid);
        res.put("clearedSeconds", remain);
        res.put("cleared", remain > 0);
        return ApiResult.ok(res);
    }

    /** POST /api/admin/rate/sensitive/clear-all 清空全部敏感词冷却。 */
    @PostMapping("/sensitive/clear-all")
    public ApiResult<Map<String, Object>> clearAllSensitive() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限解除限流");
        int n = service.clearAllSensitive();
        Map<String, Object> res = new java.util.LinkedHashMap<>();
        res.put("clearedCount", n);
        return ApiResult.ok(res);
    }
}
