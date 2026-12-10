package com.ojtime.web.limit;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 内容字数限制读取接口（阶段143）。
 *
 * <p>{@code GET /api/limits}：登录用户可读，供前端各发布表单做 {@code maxlength} 与
 * 字数计数器（返回 {@code key -> 上限} 的 map，键见 {@link LimitSettings}）。</p>
 *
 * <p>不在 SecurityConfig 白名单内，落入 {@code anyRequest().authenticated()}，未登录返回 401。</p>
 */
@RestController
@RequestMapping("/api")
public class LimitController {

    private final LimitSettings settings;

    public LimitController(LimitSettings settings) {
        this.settings = settings;
    }

    /** GET /api/limits 当前生效的字数上限。 */
    @GetMapping("/limits")
    public ApiResult<Map<String, String>> limits() {
        return ApiResult.ok(settings.readPublic());
    }
}
