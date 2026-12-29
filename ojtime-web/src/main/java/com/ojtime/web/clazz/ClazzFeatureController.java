package com.ojtime.web.clazz;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 当前用户的「可用功能」接口（阶段68）。
 *
 * <p>{@code GET /api/my-features}：返回当前用户可用的前端功能集合（合并其所在班级的开关）。</p>
 * <ul>
 *   <li>教师/管理员：恒为全部可用（不受班级开关限制）。</li>
 *   <li>学生：所在（未删除）班级的并集；无班级 → 采用各功能默认值。</li>
 * </ul>
 *
 * <p>供前端路由守卫 / 导航显隐判断（如 {@code shop}）。需登录（未登录由 SecurityConfig 拦下）。</p>
 */
@RestController
@RequestMapping("/api")
public class ClazzFeatureController {

    private final ClazzFeatureService clazzFeatureService;

    public ClazzFeatureController(ClazzFeatureService clazzFeatureService) {
        this.clazzFeatureService = clazzFeatureService;
    }

    /** GET /api/my-features 当前用户可用功能（feature → 是否可用）。 */
    @GetMapping("/my-features")
    public ApiResult<Map<String, Boolean>> myFeatures() {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(clazzFeatureService.myFeatures(cu));
    }
}
