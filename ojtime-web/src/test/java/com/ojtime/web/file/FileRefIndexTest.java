package com.ojtime.web.file;

import com.ojtime.web.file.service.FileRefIndex;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link FileRefIndex} 单测（137）：正文内嵌图 {@code /api/files/{id}} 的
 * <b>id 边界精确</b>解析，以及「引用类型 → 前端路由」映射。
 */
class FileRefIndexTest {

    // ---------------- id 边界：不误匹配 ----------------

    @Test
    void 不把斜杠2误判成斜杠20() {
        // /api/files/2 不应命中 /api/files/20
        assertFalse(FileRefIndex.containsRef("![](/api/files/20)", 2),
                "/api/files/20 不应命中 fileId=2");
        assertFalse(FileRefIndex.containsRef("![](/api/files/200)", 20),
                "/api/files/200 不应命中 fileId=20");
        assertTrue(FileRefIndex.containsRef("![](/api/files/20)", 20),
                "/api/files/20 应命中 fileId=20");
        assertEquals(Set.of(20L), FileRefIndex.extractIds("![x](/api/files/20)"));
    }

    @Test
    void 不把长id前缀误匹配() {
        assertEquals(Set.of(123L), FileRefIndex.extractIds("见 /api/files/123"));
        assertFalse(FileRefIndex.containsRef("见 /api/files/123", 1));
        assertFalse(FileRefIndex.containsRef("见 /api/files/123", 12));
    }

    // ---------------- id 边界：合法结尾均应命中 ----------------

    @Test
    void 各种合法结尾都能命中() {
        assertTrue(FileRefIndex.containsRef("![](/api/files/2)", 2), "右括号结尾");
        assertTrue(FileRefIndex.containsRef("/api/files/2?x=1", 2), "查询串结尾");
        assertTrue(FileRefIndex.containsRef("<img src=\"/api/files/2\">", 2), "双引号结尾");
        assertTrue(FileRefIndex.containsRef("<img src='/api/files/2'>", 2), "单引号结尾");
        assertTrue(FileRefIndex.containsRef("结尾是 /api/files/2", 2), "行尾");
        assertTrue(FileRefIndex.containsRef("/api/files/2 后面是空格", 2), "空格结尾");
        assertTrue(FileRefIndex.containsRef("/api/files/2\n下一行", 2), "换行结尾");
        assertTrue(FileRefIndex.containsRef("/api/files/2.jpg", 2), "点结尾（非数字）");
    }

    @Test
    void 多图与去重() {
        String text = "![a](/api/files/2) 和 ![b](/api/files/20) 还有 ![c](/api/files/2)";
        Set<Long> ids = FileRefIndex.extractIds(text);
        assertEquals(Set.of(2L, 20L), ids, "提取 {2,20} 且去重");
        assertTrue(FileRefIndex.containsRef(text, 2));
        assertTrue(FileRefIndex.containsRef(text, 20));
        assertFalse(FileRefIndex.containsRef(text, 200));
    }

    @Test
    void 无关文本返回空() {
        assertTrue(FileRefIndex.extractIds(null).isEmpty());
        assertTrue(FileRefIndex.extractIds("").isEmpty());
        assertTrue(FileRefIndex.extractIds("普通文本，无图片").isEmpty());
        assertTrue(FileRefIndex.extractIds("/api/files/").isEmpty(), "缺 id 不算引用");
        assertTrue(FileRefIndex.extractIds("/other/files/2").isEmpty(),
                "不含 /api/files/ 前缀不算引用");
        assertTrue(FileRefIndex.extractIds("files/2").isEmpty(), "相对片段不算引用");
    }

    // ---------------- 类型 → 前端路由映射 ----------------

    @Test
    void 引用类型到前端路由映射() {
        assertEquals("/discussions/12", FileRefIndex.urlOf(FileRefIndex.DISCUSSION, 12, null));
        assertEquals("/announcements/3", FileRefIndex.urlOf(FileRefIndex.ANNOUNCEMENT, 3, null));
        assertEquals("/solutions/7", FileRefIndex.urlOf(FileRefIndex.SOLUTION, 7, null));
        assertEquals("/problems/1001", FileRefIndex.urlOf(FileRefIndex.PROBLEM, 55, "1001"),
                "题目用 pid 而非内部 id");
        assertEquals("/problems/55", FileRefIndex.urlOf(FileRefIndex.PROBLEM, 55, null),
                "pid 缺失时退化为 id");
        assertEquals("/user/9", FileRefIndex.urlOf(FileRefIndex.AVATAR, 9, null));
        assertEquals("/admin/banners", FileRefIndex.urlOf(FileRefIndex.BANNER, 4, null));
        assertEquals("/admin/settings", FileRefIndex.urlOf(FileRefIndex.SETTING, 1, null));
        assertEquals(null, FileRefIndex.urlOf("UNKNOWN", 1, null));
        assertEquals(null, FileRefIndex.urlOf(null, 1, null));
    }
}
