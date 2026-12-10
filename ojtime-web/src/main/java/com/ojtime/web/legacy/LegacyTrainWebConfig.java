package com.ojtime.web.legacy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 旧训练模块软下线拦截器注册（2026-11-11）。
 *
 * <p>把 {@link LegacyTrainInterceptor} 绑定到 train / teachplan 五类旧接口路径上。
 * 仅注册拦截规则，不改动任何业务 Controller；开关 {@code ojtime.legacy-train.enabled}
 * 默认 false（下线），置 true 即恢复旧接口。题单（/api/training/**）不受影响。</p>
 */
@Configuration
public class LegacyTrainWebConfig implements WebMvcConfigurer {

    private final LegacyTrainProperties properties;
    private final ObjectMapper objectMapper;

    public LegacyTrainWebConfig(LegacyTrainProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new LegacyTrainInterceptor(properties, objectMapper))
                .addPathPatterns(LegacyTrainInterceptor.OFFLINE_PATTERNS);
    }
}
