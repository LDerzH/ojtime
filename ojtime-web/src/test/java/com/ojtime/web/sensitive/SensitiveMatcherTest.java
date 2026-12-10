package com.ojtime.web.sensitive;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveMatcherTest {

    @Test
    void matchesMultiplePatterns() {
        SensitiveMatcher m = SensitiveMatcher.build(List.of("abc", "bc", "xyz"));
        var hits = m.matchAll("zabcxyz");
        assertThat(hits).isNotEmpty();
        // "abc"@1..4 与 "bc"@2..4 均应命中
        assertThat(hits.stream().anyMatch(h -> h.start() == 1 && h.end() == 4)).isTrue();
        assertThat(hits.stream().anyMatch(h -> h.start() == 2 && h.end() == 4)).isTrue();
    }

    @Test
    void suffixPatternViaFailLink() {
        SensitiveMatcher m = SensitiveMatcher.build(List.of("he", "she", "hers"));
        var hits = m.matchAll("ushers");
        // "she"(1,4) 与 "hers"(2,6)
        assertThat(hits.stream().anyMatch(h -> h.start() == 1 && h.end() == 4)).isTrue();
        assertThat(hits.stream().anyMatch(h -> h.start() == 2 && h.end() == 6)).isTrue();
    }

    @Test
    void noMatch() {
        SensitiveMatcher m = SensitiveMatcher.build(List.of("badword"));
        assertThat(m.matchAll("hello world")).isEmpty();
    }

    @Test
    void emptyPatternsSafe() {
        SensitiveMatcher m = SensitiveMatcher.build(List.of());
        assertThat(m.matchAll("anything")).isEmpty();
        assertThat(m.patternCount()).isZero();
    }
}
