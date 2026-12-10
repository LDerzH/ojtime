package com.ojtime.web.ai.provider;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 降级实现（方案 v2 §11.1「未配置 AI 时注入 Fallback 实现」）。
 *
 * <p>当 {@code ojtime.ai.provider=fallback} 时被装配；{@link #available()} 恒为 false，
 * 因此所有 AI 功能都会走「降级模板文本」，<b>系统完整可用、绝不报错</b>。</p>
 *
 * <p>{@link #generate} 永远不会被上层在 available=false 时调用（上层会直接降级），
 * 但为保证健壮性仍抛出 {@link AiProviderException}。</p>
 */
@Component
@ConditionalOnProperty(prefix = "ojtime.ai", name = "provider", havingValue = "fallback")
public class FallbackAiProvider implements AiProvider {

    @Override
    public String kind() {
        return "fallback";
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public AiGeneration generate(String taskType, String systemPrompt, String userPrompt) {
        throw new AiProviderException("AI 未配置（降级模式）");
    }
}
