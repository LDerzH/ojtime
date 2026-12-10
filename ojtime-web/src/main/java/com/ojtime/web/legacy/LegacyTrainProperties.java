package com.ojtime.web.legacy;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 旧训练模块（train 训练系统 + teachplan 教学计划）软下线总开关。
 *
 * <p>对应 application.yml 的 {@code ojtime.legacy-train} 前缀。</p>
 * <ul>
 *   <li>{@code enabled=false}（默认）：旧训练/教学计划接口全部返回 410，即软下线；</li>
 *   <li>{@code enabled=true}：旧接口恢复可用（一键回滚，无需重新发版）。</li>
 * </ul>
 *
 * <p>2026-11-11 起被「个性化学习规划」新模块替代；题单（/api/training/**）不在本开关范围内，
 * 继续正常提供服务。</p>
 */
@Component
@ConfigurationProperties(prefix = "ojtime.legacy-train")
public class LegacyTrainProperties {

    /** 是否启用旧训练模块。默认 false（下线）；置 true 可一键恢复旧接口。 */
    private boolean enabled = false;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
