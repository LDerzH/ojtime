package com.ojtime.web.setting;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;

/**
 * 系统设置公开接口。
 *
 * <p>{@code GET /api/settings} 公开可读（SecurityConfig 已 permitAll），
 * 返回所有公开设置项（含默认值兜底），供前端渲染站点名 / Dashboard 文案。</p>
 */
@RestController
@RequestMapping("/api/settings")
public class SettingController {

    private final SystemSettingService settingService;

    public SettingController(SystemSettingService settingService) {
        this.settingService = settingService;
    }

    /** GET /api/settings 返回所有公开设置项 map。 */
    @GetMapping
    public ApiResult<Map<String, String>> getAll(@RequestParam(required = false) Set<String> keys) {
        return ApiResult.ok(keys == null ? settingService.getAll() : settingService.getBatch(keys));
    }
}
