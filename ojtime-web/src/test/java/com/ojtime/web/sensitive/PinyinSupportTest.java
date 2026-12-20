package com.ojtime.web.sensitive;

import org.junit.jupiter.api.Test;

import static com.ojtime.web.sensitive.PinyinSupport.SEP;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 拼音支持单测（字→拼音表加载、整串转换、纯中文判定）。
 */
class PinyinSupportTest {

    @Test
    void tableLoaded() {
        assertThat(PinyinSupport.size()).isGreaterThan(10000);
    }

    @Test
    void convertsChineseToPinyin() {
        assertThat(PinyinSupport.toPinyin("草泥马")).isEqualTo("cao" + SEP + "ni" + SEP + "ma" + SEP);
        assertThat(PinyinSupport.toPinyin("操你妈")).isEqualTo("cao" + SEP + "ni" + SEP + "ma" + SEP);
        assertThat(PinyinSupport.toPinyin("测试")).isEqualTo("ce" + SEP + "shi" + SEP);
    }

    @Test
    void keepsNonChineseAsIs() {
        assertThat(PinyinSupport.toPinyin("hello")).isEqualTo("hello");
        assertThat(PinyinSupport.toPinyin("abc草")).isEqualTo("abc" + SEP + "cao" + SEP);
    }

    @Test
    void chineseDetection() {
        assertThat(PinyinSupport.hasChinese("cao草")).isTrue();
        assertThat(PinyinSupport.hasChinese("hello")).isFalse();
        assertThat(PinyinSupport.allChinese("草泥马")).isTrue();
        assertThat(PinyinSupport.allChinese("草a")).isFalse();
        assertThat(PinyinSupport.allChinese("")).isFalse();
    }
}
