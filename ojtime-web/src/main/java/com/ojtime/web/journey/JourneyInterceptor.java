package com.ojtime.web.journey;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ApiResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import jakarta.servlet.ServletException;
import jakarta.servlet.Filter;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.nio.charset.StandardCharsets;

/**
 * 个人训练（journey）软下线拦截器（2026-11-19）。
 *
 * <p>用 Servlet Filter（最高优先级，先于安全链）实现：当 {@link JourneyProperties#isEnabled()} 为 false（默认）时，对 {@code /api/journey/**}
 * 统一返回 <b>HTTP 410 Gone</b> + 中文 JSON 提示；置 true 即一键开放，无需重新发版。</p>
 *
 * <p>前端入口同时摘除（导航「个人训练」与 /journey 路由注释掉），入口开关见
 * {@code src/components/layout/AppHeader.vue}、{@code src/router/index.ts}。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class JourneyInterceptor implements Filter {

    /** 下线接口的 Ant 路径模式。 */
    public static final String[] OFFLINE_PATTERNS = {
            "/api/journey/**",
    };

    private final JourneyProperties properties;
    private final ObjectMapper objectMapper;

    public JourneyInterceptor(JourneyProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) req;
        HttpServletResponse response = (HttpServletResponse) res;
        if (properties.isEnabled() || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(req, res);
            return;
        }
        response.setStatus(HttpServletResponse.SC_GONE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(
                ApiResult.error(410, "该功能暂未开放：个人训练正在内测中。")));
    }
}
