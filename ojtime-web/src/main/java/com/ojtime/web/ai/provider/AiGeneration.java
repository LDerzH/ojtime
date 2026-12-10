package com.ojtime.web.ai.provider;

/**
 * 一次 AI 生成的产物（不可变）。
 *
 * <p>{@code fallback=true} 表示这是<b>降级模板文本</b>（AI 未配置 / 全部失败 / 被关闭时），
 * 不是模型产出；调用方据此落 {@code ai_task.status=FALLBACK}。</p>
 */
public final class AiGeneration {

    private final String text;
    private final String provider;
    private final String model;
    private final boolean fallback;

    private AiGeneration(String text, String provider, String model, boolean fallback) {
        this.text = text == null ? "" : text;
        this.provider = provider;
        this.model = model;
        this.fallback = fallback;
    }

    /** 模型成功产出。 */
    public static AiGeneration ok(String text, String provider, String model) {
        return new AiGeneration(text, provider, model, false);
    }

    /** 降级模板文本（非模型产出）。 */
    public static AiGeneration fallback(String text, String provider) {
        return new AiGeneration(text, provider, null, true);
    }

    public String getText() {
        return text;
    }

    public String getProvider() {
        return provider;
    }

    public String getModel() {
        return model;
    }

    public boolean isFallback() {
        return fallback;
    }
}
