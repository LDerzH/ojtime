package com.ojtime.web.ai.dto;

import lombok.Data;

/**
 * 一个大模型服务商配置项（{@code ai.providers} JSON 数组的一项）。
 *
 * <p>数组顺序即调用优先级；调用时按顺序尝试，某个失败则自动切换到下一个（failover）。</p>
 */
@Data
public class AiProvider {

    /** 展示名（唯一标识，用于掩码保存时对回原 key）。 */
    private String name;

    /** OpenAI 兼容 base URL（如 https://api.deepseek.com/v1）。 */
    private String baseUrl;

    /** API Key（<b>敏感</b>，对外仅掩码）。 */
    private String apiKey;

    /** 模型名。 */
    private String model;

    /** 是否启用。 */
    private Boolean enabled;

    /** 三项齐全且启用，才可参与调用。 */
    public boolean usable() {
        return Boolean.TRUE.equals(enabled)
                && notBlank(baseUrl)
                && notBlank(apiKey)
                && notBlank(model);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
