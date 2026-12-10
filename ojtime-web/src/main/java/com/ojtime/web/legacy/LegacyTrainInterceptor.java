package com.ojtime.web.legacy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * 旧训练模块软下线拦截器（2026-11-11）。
 *
 * <p>当 {@link LegacyTrainProperties#isEnabled()} 为 false（默认）时，对旧训练系统（train）与
 * 旧教学计划（teachplan）的全部接口统一返回 <b>HTTP 410 Gone</b> + 中文 JSON 提示；
 * 置 true 后本拦截器直接放行，旧接口一键恢复。</p>
 *
 * <p>拦截路径（Ant 风格，由 {@link LegacyTrainWebConfig} 注册，路径模式与本类常量保持一致）：</p>
 * <ul>
 *   <li>{@code /api/train/**}（含 /api/train/exams）</li>
 *   <li>{@code /api/teacher-ai-config/**}</li>
 *   <li>{@code /api/admin/teacher-ai/**}</li>
 *   <li>{@code /api/teach-plans/**}</li>
 *   <li>{@code /api/clazz/{clazzId}/teach-plan/**}（精确到 teach-plan 段，不误伤 /api/clazz 下其他功能）</li>
 * </ul>
 *
 * <p>题单接口 {@code /api/training/**} 不在拦截范围内，继续正常服务。</p>
 */
public class LegacyTrainInterceptor implements HandlerInterceptor {

    /** 下线接口的 Ant 路径模式（与 LegacyTrainWebConfig 注册的模式一致）。 */
    public static final String[] OFFLINE_PATTERNS = {
            "/api/train/**",
            "/api/teacher-ai-config/**",
            "/api/admin/teacher-ai/**",
            "/api/teach-plans/**",
            "/api/clazz/*/teach-plan/**",
    };

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final LegacyTrainProperties properties;
    private final ObjectMapper objectMapper;

    public LegacyTrainInterceptor(LegacyTrainProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        // 总开关打开 → 旧模块恢复可用，全部放行
        if (properties.isEnabled()) {
            return true;
        }
        // CORS 预检放行，避免浏览器跨域探测被 410 干扰
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI();
        if (path != null && isOfflinePath(path)) {
            writeGone(response);
            return false;
        }
        return true;
    }

    /** 判断路径是否命中任一旧模块模式（包级可见，便于单元测试）。 */
    static boolean isOfflinePath(String path) {
        for (String pattern : OFFLINE_PATTERNS) {
            if (PATH_MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    /** 直接写 410 JSON（沿用 ApiResult 统一响应风格）。 */
    private void writeGone(HttpServletResponse response) throws java.io.IOException {
        response.setStatus(HttpServletResponse.SC_GONE);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(),
                ApiResult.error(410, "该功能已下线：旧训练系统与教学计划已停用，课后作业请使用「题单」，个性化训练请使用「学习规划」。"));
    }
}
