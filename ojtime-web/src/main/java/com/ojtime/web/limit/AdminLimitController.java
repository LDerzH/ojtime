package com.ojtime.web.limit;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 内容字数限制管理接口（阶段143）。
 *
 * <p>挂 {@code /api/admin/**} 下：URL 级闸门 = 已登录 + 任意管理类权限点；
 * 方法内部再校验管理员权限点 {@code system.setting}（见 {@link LimitSettings#update}）。</p>
 */
@RestController
@RequestMapping("/api/admin/limit")
public class AdminLimitController {

    private final LimitSettings settings;

    public AdminLimitController(LimitSettings settings) {
        this.settings = settings;
    }

    /** GET /api/admin/limit/settings 读取当前字数限制配置。 */
    @GetMapping("/settings")
    public ApiResult<Map<String, String>> get() {
        return ApiResult.ok(settings.readAll());
    }

    /** PUT /api/admin/limit/settings 批量写入 {key: value}（exemptStaff 为布尔，其余为正整数）。 */
    @PutMapping("/settings")
    public ApiResult<Map<String, String>> update(@RequestBody Map<String, String> updates) {
        return ApiResult.ok(settings.update(updates));
    }
}
