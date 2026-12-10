package com.ojtime.web.ai.provider;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 降级实现：不可用、generate 抛异常（上层据此降级）。 */
class FallbackAiProviderTest {

    private final FallbackAiProvider provider = new FallbackAiProvider();

    @Test
    void alwaysUnavailable() {
        assertFalse(provider.available());
        assertEquals("fallback", provider.kind());
    }

    @Test
    void generateThrows() {
        assertThrows(AiProviderException.class,
                () -> provider.generate("HINT_DRAFT", "s", "u"));
    }

    @Test
    void generationFactories() {
        AiGeneration ok = AiGeneration.ok("hi", "deepseek", "deepseek-chat");
        assertFalse(ok.isFallback());
        assertEquals("hi", ok.getText());
        assertEquals("deepseek", ok.getProvider());
        assertEquals("deepseek-chat", ok.getModel());

        AiGeneration fb = AiGeneration.fallback("模板", "fallback");
        assertTrue(fb.isFallback());
        assertEquals("模板", fb.getText());
    }
}
