package com.ojtime.web.config;

import com.ojtime.judge.JudgeService;
import com.ojtime.judge.SimpleJudgeService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 判题服务装配。
 *
 * <p>将 judge-core 的 SimpleJudgeService 作为 Spring Bean 注入，
 * 供 JudgeDispatcher 复用（内部封装 isolate 沙箱）。</p>
 */
@Configuration
public class JudgeConfig {

    @Bean
    public JudgeService judgeService() {
        return new SimpleJudgeService();
    }
}
