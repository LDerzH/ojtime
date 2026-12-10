package com.ojtime.web.ai.provider;

/**
 * AI 提供方调用失败（未配置 / 连接失败 / 超时 / 解析失败）。
 *
 * <p>仅在 provider 层内部抛出；上层 {@code AiGenerationService} 一律捕获并降级，
 * <b>不</b>向上冒泡到主流程。</p>
 */
public class AiProviderException extends RuntimeException {

    public AiProviderException(String message) {
        super(message);
    }
}
