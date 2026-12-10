package com.ojtime.web.journey;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 个人训练（journey）软下线总开关。
 *
 * <p>对应 application.yml 的 {@code ojtime.journey} 前缀。</p>
 * <ul>
 *   <li>{@code enabled=false}（默认）：/api/journey/** 全部返回 410，即软下线；</li>
 *   <li>{@code enabled=true}：接口恢复可用（一键回滚，无需重新发版）。</li>
 * </ul>
 *
 * <p>2026-11-19 上线当天按站主要求先隐藏，功能已完整实现，开放时只需把开关置 true
 * 并恢复前端导航与路由入口。</p>
 */
@Component
@ConfigurationProperties(prefix = "ojtime.journey")
public class JourneyProperties {

    /** 是否启用个人训练。默认 false（隐藏）；置 true 可一键开放。 */
    private boolean enabled = false;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
