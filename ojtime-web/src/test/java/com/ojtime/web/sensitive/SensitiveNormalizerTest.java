package com.ojtime.web.sensitive;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveNormalizerTest {

    @Test
    void stripsWhitespaceAndPunctuation() {
        SensitiveNormalizer.Normalized n = SensitiveNormalizer.normalize("测 试，词。", false);
        assertThat(n.text()).isEqualTo("测试词");
        // 原文下标映射：'测'=0, '试'=2, '词'=4
        assertThat(n.originalIndexOf(0)).isEqualTo(0);
        assertThat(n.originalIndexOf(1)).isEqualTo(2);
        assertThat(n.originalIndexOf(2)).isEqualTo(4);
        assertThat(n.originalIndexOf(3)).isEqualTo(6); // 末尾
    }

    @Test
    void fullWidthAndCaseToHalfWidthLower() {
        SensitiveNormalizer.Normalized n = SensitiveNormalizer.normalize("ＡＢＣ", false);
        assertThat(n.text()).isEqualTo("abc");
    }

    @Test
    void traditionalToSimplifiedWhenEnabled() {
        SensitiveNormalizer.Normalized on = SensitiveNormalizer.normalize("測試", true);
        assertThat(on.text()).isEqualTo("测试");
        SensitiveNormalizer.Normalized off = SensitiveNormalizer.normalize("測試", false);
        assertThat(off.text()).isEqualTo("測試");
    }

    @Test
    void emptyInput() {
        assertThat(SensitiveNormalizer.normalize(null, true).text()).isEmpty();
        assertThat(SensitiveNormalizer.normalize("   ", true).text()).isEmpty();
    }
}
