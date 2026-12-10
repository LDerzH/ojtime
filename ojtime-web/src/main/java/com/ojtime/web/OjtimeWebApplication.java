package com.ojtime.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

/**
 * OJTime Web 后端主入口。
 *
 * <p>阶段2：最小评测闭环。内置判题调度器（JudgeDispatcher）随应用启动，
 * 轮询 record 表中的 WAITING 任务并调用 judge-core 判题。</p>
 *
 * <p>阶段3：无状态 JWT 认证（SecurityConfig），不依赖默认内存用户，
 * 故排除 UserDetailsServiceAutoConfiguration 以消除启动日志里的
 * “generated security password” 误导信息。</p>
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class OjtimeWebApplication {

    public static void main(String[] args) {
        SpringApplication.run(OjtimeWebApplication.class, args);
    }
}
