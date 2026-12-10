package com.ojtime.web.problem;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TagCategories} 标签维度白名单测试。
 *
 * <p>「整体替换」（125）：旧的 9 个分类值（basic/algorithm/...）已作废，
 * 改为规范标签库的 4 个维度：knowledge / source / type / year。</p>
 */
class TagCategoriesTest {

    @Test
    void 合法维度值恰好4个且顺序固定() {
        assertEquals(4, TagCategories.VALUES.size());
        assertEquals("knowledge", TagCategories.VALUES.get(0));
        assertEquals("year", TagCategories.VALUES.get(TagCategories.VALUES.size() - 1));
    }

    @Test
    void 四个合法值全部isValid() {
        String[] expected = {"knowledge", "source", "type", "year"};
        assertEquals(expected.length, TagCategories.VALUES.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], TagCategories.VALUES.get(i));
            assertTrue(TagCategories.isValid(expected[i]));
        }
    }

    @Test
    void null与空串视为未指定合法() {
        assertTrue(TagCategories.isValid(null));
        assertTrue(TagCategories.isValid(""));
    }

    @Test
    void 未知值非法且大小写敏感() {
        assertFalse(TagCategories.isValid("unknown"));
        assertFalse(TagCategories.isValid("BASIC"));
        assertFalse(TagCategories.isValid("basic"));
        assertFalse(TagCategories.isValid("knowledge "));
    }

    @Test
    void label已知返回中文未知返回原值() {
        assertEquals("知识点", TagCategories.label("knowledge"));
        assertEquals("来源 / 赛事", TagCategories.label("source"));
        assertEquals("年份", TagCategories.label("year"));
        assertEquals("__nope__", TagCategories.label("__nope__"));
    }

    @Test
    void all返回全部映射且为副本() {
        Map<String, String> all = TagCategories.all();
        assertEquals(4, all.size());
        assertEquals("题型", all.get("type"));
        // 副本语义：改返回值不影响后续调用
        all.put("hacked", "x");
        assertEquals(4, TagCategories.all().size());
        assertFalse(TagCategories.all().containsKey("hacked"));
    }

    @Test
    void VALUES只读() {
        assertThrows(UnsupportedOperationException.class, () -> TagCategories.VALUES.add("x"));
    }
}
