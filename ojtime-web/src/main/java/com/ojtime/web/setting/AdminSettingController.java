package com.ojtime.web.setting;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.live.LiveUpdates;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 系统设置管理接口。
 *
 * <p>路径挂在 {@code /api/admin/settings} 下，SecurityConfig 保证至少教师/管理员可进入；
 * 具体读写再在 {@link SystemSettingService} 内校验仅管理员（permission&gt;=100）。</p>
 */
@RestController
@RequestMapping("/api/admin/settings")
public class AdminSettingController {

    private final SystemSettingService settingService;
    private final AlertSettings alertSettings;
    private final LiveUpdates live;

    public AdminSettingController(SystemSettingService settingService, AlertSettings alertSettings, LiveUpdates live) {
        this.settingService = settingService;
        this.alertSettings = alertSettings;
        this.live = live;
    }

    /** GET /api/admin/settings 读取当前设置（仅管理员）。 */
    @GetMapping
    public ApiResult<Map<String, String>> get() {
        return ApiResult.ok(settingService.getAllForAdmin());
    }

    /** PUT /api/admin/settings 批量写入 {key: value}（仅管理员，仅白名单 key）。 */
    @PutMapping
    public ApiResult<Map<String, String>> update(@RequestBody Map<String, String> body) {
        var settings = settingService.set(body);
        if (body.containsKey(SystemSettingService.DUEL_ENABLED)) live.everyone(LiveUpdates.SETTINGS);
        return ApiResult.ok(settings);
    }

    /** POST /api/admin/settings/alert-test 用当前已保存的配置发送测试告警（仅管理员）。 */
    @PostMapping("/alert-test")
    public ApiResult<Map<String, Object>> testAlert() {
        return ApiResult.ok(alertSettings.test());
    }
}
