package com.ojtime.judge.checker;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DiffChecker 纯单元测试（不依赖 isolate）。
 *
 * <p>重点验证 trim 模式：忽略行首尾空白、忽略文件末尾空行；
 * 以及精确模式的开关行为。另覆盖 WA 差异描述 {@code describeDiff} 的多场景。</p>
 */
class DiffCheckerTest {

    private final DiffChecker trim = new DiffChecker();
    private final DiffChecker exact = new DiffChecker(true);

    @Test
    void 相同内容判AC() {
        assertTrue(trim.compare("8\n", "8\n"));
    }

    @Test
    void 行尾空白应判AC() {
        assertTrue(trim.compare("8\n", "8   \n"));
        assertTrue(trim.compare("8  \n9 \n", "8\n9\n"));
    }

    @Test
    void 行首空白应判AC() {
        assertTrue(trim.compare("8\n", "  8\n"));
    }

    @Test
    void 末尾空行应判AC() {
        assertTrue(trim.compare("8\n", "8\n\n\n"));
        assertTrue(trim.compare("8\n9\n", "8\n9\n\n\n\n"));
    }

    @Test
    void 无末尾换行与有末尾换行应判AC() {
        assertTrue(trim.compare("8", "8\n"));
    }

    @Test
    void 内容不同应判WA() {
        assertFalse(trim.compare("8\n", "9\n"));
        assertFalse(trim.compare("8\n9\n", "8\n10\n"));
    }

    @Test
    void 精确模式不忽略空白() {
        assertFalse(exact.compare("8\n", "8  \n"));
        assertFalse(exact.compare("8\n", "8\n\n"));
    }

    @Test
    void 精确模式相同才判AC() {
        assertTrue(exact.compare("8\n", "8\n"));
    }

    // ------------------------------------------------------------------
    // describeDiff：WA 差异描述
    // ------------------------------------------------------------------

    @Test
    void 描述_第一行内容不同() {
        String d = trim.describeDiff("8\n", "9\n");
        assertEquals("第 1 行不一致：期望 `8`，实际 `9`", d);
    }

    @Test
    void 描述_指出第一处差异而非后续() {
        // 第 2 行才是第一处差异；不应误报第 1 行
        String d = trim.describeDiff("a\nb\nc\n", "a\nB\nc\n");
        assertNotNull(d);
        assertTrue(d.startsWith("第 2 行不一致："), d);
        assertTrue(d.contains("期望 `b`"), d);
        assertTrue(d.contains("实际 `B`"), d);
    }

    @Test
    void 描述_行内空白数量不同带提示() {
        String d = trim.describeDiff("3 5\n", "3  5\n");
        assertEquals("第 1 行不一致：期望 `3 5`，实际 `3  5`（空白数量不同）", d);
    }

    @Test
    void 描述_行数不同_实际更短() {
        String d = trim.describeDiff("7\n8\n9\n", "7\n8\n");
        assertNotNull(d);
        assertTrue(d.startsWith("第 3 行不一致："), d);
        assertTrue(d.contains("期望 `9`"), d);
        assertTrue(d.contains("实际（无此行）"), d);
        assertTrue(d.contains("你的输出共 2 行，标准答案 3 行"), d);
    }

    @Test
    void 描述_行数不同_实际更长() {
        String d = trim.describeDiff("7\n8\n", "7\n8\n9\n");
        assertNotNull(d);
        assertTrue(d.startsWith("第 3 行不一致："), d);
        assertTrue(d.contains("期望（无此行）"), d);
        assertTrue(d.contains("实际 `9`"), d);
        assertTrue(d.contains("你的输出共 3 行，标准答案 2 行"), d);
    }

    @Test
    void 描述_实际为空() {
        String d = trim.describeDiff("8\n", "");
        assertEquals("第 1 行不一致：期望 `8`，实际（无输出）", d);
    }

    @Test
    void 描述_期望为空但有输出() {
        String d = trim.describeDiff("", "xxx\n");
        assertEquals("第 1 行不一致：期望（无输出），实际 `xxx`", d);
    }

    @Test
    void 描述_中间空行() {
        // trim 模式下中间空行参与比对
        String d = trim.describeDiff("8\n\n9\n", "8\n9\n");
        assertNotNull(d);
        assertTrue(d.startsWith("第 2 行不一致："), d);
        assertTrue(d.contains("期望（空行）"), d);
        assertTrue(d.contains("实际 `9`"), d);
    }

    @Test
    void 描述_trim模式忽略行首尾空白故不报差异() {
        // 仅行首尾空白/末尾空行不同 → trim 判定 AC → describeDiff 返回 null
        assertNull(trim.describeDiff("8\n", "  8   \n\n\n"));
    }

    @Test
    void 描述_exact模式按字节并注明精确比对() {
        String d = exact.describeDiff("8\n", "8  \n");
        assertNotNull(d);
        assertTrue(d.startsWith("第 1 行不一致："), d);
        assertTrue(d.contains("精确比对"), d);
    }

    @Test
    void 描述_exact模式末尾换行差异() {
        // 精确模式：多一个末尾换行即不一致
        String d = exact.describeDiff("8", "8\n");
        assertNotNull(d);
        assertTrue(d.contains("第 2 行不一致"), d);
        assertTrue(d.contains("期望（无此行）"), d);
        assertTrue(d.contains("实际（空行）"), d);
        assertTrue(d.contains("精确比对"), d);
    }

    @Test
    void 描述_完全一致时返回null() {
        assertNull(trim.describeDiff("8\n", "8\n"));
        assertNull(exact.describeDiff("8\n", "8\n"));
        assertNull(trim.describeDiff(null, null));
    }

    @Test
    void 描述_null安全且不抛异常() {
        assertDoesNotThrow(() -> trim.describeDiff(null, "x\n"));
        assertDoesNotThrow(() -> trim.describeDiff("x\n", null));
        assertDoesNotThrow(() -> exact.describeDiff(null, "x\n"));
        assertNotNull(trim.describeDiff(null, "x\n"));
        assertNotNull(trim.describeDiff("x\n", null));
        // null 视作空串：期望空、实际有输出
        assertEquals("第 1 行不一致：期望（无输出），实际 `x`", trim.describeDiff(null, "x\n"));
    }

    @Test
    void 描述_超长行截断() {
        String longExp = "a".repeat(200);
        String longAct = "a".repeat(199) + "b";
        String d = trim.describeDiff(longExp, longAct);
        assertNotNull(d);
        assertTrue(d.contains("..."), d);
        // 差异在行末（第 200 字符），窗口应移动到差异附近，使实际侧露出 b
        assertTrue(d.contains("b`"), d);
        // 两个片段各截断到 80 字符 + "..."，整体远小于原始 400 字符
        assertTrue(d.length() < 200, "描述应被截断，实际长度 " + d.length());
    }

    @Test
    void 描述_超长行截断_保留前80字符() {
        String longAct = "a".repeat(199) + "b";
        String d = trim.describeDiff("hello", longAct);
        assertNotNull(d);
        assertTrue(d.contains("`" + "a".repeat(80) + "...`"), d);
    }
}
