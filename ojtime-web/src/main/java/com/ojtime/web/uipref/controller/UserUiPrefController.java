package com.ojtime.web.uipref.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.uipref.dto.UiPrefRequest;
import com.ojtime.web.uipref.dto.UiPrefVO;
import com.ojtime.web.uipref.service.UserUiPrefService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人界面偏好（192）—— <b>仅登录即可，只操作自己</b>。
 *
 * <ul>
 *   <li>{@code GET /api/me/ui-prefs} → {@code { adminCardOrder, ideFontSize, ideFontFamily, ideTheme, ideLayout }}
 *       （无记录 → 空数组 + IDE 默认值）</li>
 *   <li>{@code PUT /api/me/ui-prefs} body {@code { adminCardOrder?, ideFontSize?, ideFontFamily?, ideTheme?, ideLayout? }}
 *       → upsert 局部覆盖保存（未传字段保持原值）</li>
 * </ul>
 *
 * <p>URL 层：{@code SecurityConfig} 中 {@code /api/me/**} 显式 {@code authenticated()}（落在
 * permitAll 白名单之外），未登录 401。个人偏好不新增权限点。</p>
 */
@RestController
@RequestMapping("/api/me/ui-prefs")
public class UserUiPrefController {

    private final UserUiPrefService service;

    public UserUiPrefController(UserUiPrefService service) {
        this.service = service;
    }

    /** 读取当前用户偏好。 */
    @GetMapping
    public ApiResult<UiPrefVO> get() {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.get(cu.id()));
    }

    /** 保存（局部覆盖）当前用户偏好。body 缺失/非法 → 400。 */
    @PutMapping
    public ApiResult<UiPrefVO> put(@RequestBody(required = false) UiPrefRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.save(cu.id(), req));
    }
}
