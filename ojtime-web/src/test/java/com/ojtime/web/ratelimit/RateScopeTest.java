package com.ojtime.web.ratelimit;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link RateScope} 归一化 / 校验单测。 */
class RateScopeTest {

    @Test
    void normalizeTrimsLowercasesDedups() {
        Set<String> s = RateScope.normalize(List.of(" POST ", "pm", "PM", "", "record"));
        assertThat(s).containsExactly("post", "pm", "record");
    }

    @Test
    void normalizeNullReturnsEmpty() {
        assertThat(RateScope.normalize(null)).isEmpty();
    }

    @Test
    void unknownRejected() {
        assertThatThrownBy(() -> RateScope.normalize(List.of("solution")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void labels() {
        assertThat(RateScope.labelZh(RateScope.POST)).isEqualTo("发帖 / 回复");
        assertThat(RateScope.labelZh(RateScope.UPLOAD)).isEqualTo("上传图片");
        assertThat(RateScope.labelZh(null)).isEmpty();
    }
}
