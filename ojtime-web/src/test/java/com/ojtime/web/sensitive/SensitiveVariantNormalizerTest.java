package com.ojtime.web.sensitive;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 变体归一化单测（拆字/符号、emoji、重复压缩、零宽/控制符、开关行为）。
 */
class SensitiveVariantNormalizerTest {

    private static SensitiveNormalizer.Options opts(boolean sym, boolean emoji, boolean collapse) {
        return new SensitiveNormalizer.Options(false, sym, emoji, collapse);
    }

    @Test
    void symbolInsertionStrippedWhenEnabled() {
        assertThat(SensitiveNormalizer.normalize("草.泥.马", opts(true, true, true)).text())
                .isEqualTo("草泥马");
        // ⊙（U+2299）不在基准标点集内：需 stripSymbols 才剔除
        assertThat(SensitiveNormalizer.normalize("草⊙泥⊙马", opts(true, true, true)).text())
                .isEqualTo("草泥马");
    }

    @Test
    void symbolKeptWhenDisabled() {
        assertThat(SensitiveNormalizer.normalize("草⊙泥⊙马", opts(false, false, false)).text())
                .isEqualTo("草⊙泥⊙马");
    }

    @Test
    void emojiStrippedWhenEnabled() {
        assertThat(SensitiveNormalizer.normalize("草🐴泥马", opts(false, true, false)).text())
                .isEqualTo("草泥马");
        assertThat(SensitiveNormalizer.normalize("草🐴泥马", opts(true, true, false)).text())
                .isEqualTo("草泥马");
    }

    @Test
    void emojiKeptWhenDisabled() {
        assertThat(SensitiveNormalizer.normalize("草🐴泥马", opts(false, false, false)).text())
                .isEqualTo("草🐴泥马");
    }

    @Test
    void repeatedCharsCollapsedWhenEnabled() {
        assertThat(SensitiveNormalizer.normalize("草草泥泥马马", opts(false, false, true)).text())
                .isEqualTo("草泥马");
        assertThat(SensitiveNormalizer.normalize("操操操你妈", opts(false, false, true)).text())
                .isEqualTo("操你妈");
    }

    @Test
    void repeatedCharsKeptWhenDisabled() {
        assertThat(SensitiveNormalizer.normalize("草草泥泥马马", opts(false, false, false)).text())
                .isEqualTo("草草泥泥马马");
    }

    @Test
    void zeroWidthAndControlAlwaysRemoved() {
        String in = "草\u200B泥\u200D马\uFEFF";
        assertThat(SensitiveNormalizer.normalize(in, opts(false, false, false)).text())
                .isEqualTo("草泥马");
        assertThat(SensitiveNormalizer.normalize("草\u0000泥\u0007马", opts(false, false, false)).text())
                .isEqualTo("草泥马");
    }

    @Test
    void mapStillPointsToOriginal() {
        SensitiveNormalizer.Normalized n =
                SensitiveNormalizer.normalize("草草泥泥马马", opts(false, false, true));
        assertThat(n.text()).isEqualTo("草泥马");
        // 去重保留首次出现位置：草@0、泥@2、马@4、末尾=6
        assertThat(n.originalIndexOf(0)).isEqualTo(0);
        assertThat(n.originalIndexOf(1)).isEqualTo(2);
        assertThat(n.originalIndexOf(2)).isEqualTo(4);
        assertThat(n.originalIndexOf(3)).isEqualTo(6);
    }
}
