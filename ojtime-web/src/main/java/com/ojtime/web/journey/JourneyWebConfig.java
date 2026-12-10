package com.ojtime.web.journey;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * 个人训练（journey）软下线过滤器注册（2026-11-19）。
 *
 * <p>把 {@link JourneyInterceptor} 注册为 Servlet Filter，并排在最高优先级，
 * 保证先于 Spring Security 认证链生效（未登录访问也直接 410，不会先返回 401）。</p>
 *
 * <p>开关 {@code ojtime.journey.enabled} 默认 false（隐藏），置 true 即开放。</p>
 */
@Configuration
public class JourneyWebConfig {

    @Bean
    public FilterRegistrationBean<JourneyInterceptor> journeyOfflineFilter(
            JourneyProperties properties, ObjectMapper objectMapper) {
        FilterRegistrationBean<JourneyInterceptor> bean =
                new FilterRegistrationBean<>(new JourneyInterceptor(properties, objectMapper));
        bean.addUrlPatterns("/api/journey", "/api/journey/*");
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return bean;
    }
}
