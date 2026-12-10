package com.ojtime.web.problem;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DataPackageParser} 测试数据 zip 解析器测试（纯 JDK zip，不依赖网络/DB）。
 *
 * <p>重点覆盖：in/out 配对、.ans 视作输出、子目录与残留文件处理、
 * 序号排序，以及 zip-slip / 非法文件名等安全拒绝路径。</p>
 */
class DataPackageParserTest {

    /** 用给定 entry（名 → 内容）构造 zip 字节数组。 */
    private static byte[] zip(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    private static byte[] zip(String... nameContentPairs) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < nameContentPairs.length; i += 2) {
            m.put(nameContentPairs[i], nameContentPairs[i + 1]);
        }
        return zip(m);
    }

    private static DataPackageParser.ParsedPackage parse(byte[] bytes) throws IOException {
        return DataPackageParser.parse(new ByteArrayInputStream(bytes));
    }

    @Test
    void 标准inout配对按序号升序解析() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "2.in", "in2", "2.out", "out2",
                "1.in", "in1", "1.out", "out1"));
        assertEquals(2, p.caseCount());
        assertEquals(1, p.getCases().get(0).getIdx());
        assertEquals(2, p.getCases().get(1).getIdx());
        assertEquals("in1", new String(p.getCases().get(0).getIn(), StandardCharsets.UTF_8));
        assertEquals("out2", new String(p.getCases().get(1).getOut(), StandardCharsets.UTF_8));
    }

    @Test
    void 数值排序而非字典序() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "10.in", "a", "10.out", "a",
                "2.in", "b", "2.out", "b"));
        assertEquals(2, p.getCases().get(0).getIdx());
        assertEquals(10, p.getCases().get(1).getIdx());
    }

    @Test
    void ans视作输出且前导零序号归一() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "01.in", "in1", "01.ans", "ans1"));
        assertEquals(1, p.caseCount());
        assertEquals(1, p.getCases().get(0).getIdx());
        assertEquals("ans1", new String(p.getCases().get(0).getOut(), StandardCharsets.UTF_8));
    }

    @Test
    void 允许一层子目录() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "data/1.in", "in1", "data/1.out", "out1"));
        assertEquals(1, p.caseCount());
    }

    @Test
    void 忽略macOS残留文件() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "1.in", "in1", "1.out", "out1",
                "__MACOSX/1.in", "junk", "__MACOSX/._1.out", "junk",
                "._1.out", "junk", ".DS_Store", "junk", "Thumbs.db", "junk"));
        assertEquals(1, p.caseCount());
    }

    @Test
    void 缺少输出文件报错() throws IOException {
        byte[] bytes = zip("1.in", "in1", "1.out", "out1", "2.in", "in2");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> parse(bytes));
        assertTrue(ex.getMessage().contains("2"), ex.getMessage());
        assertTrue(ex.getMessage().contains("缺少输出文件"), ex.getMessage());
    }

    @Test
    void 交互模式允许只有输入() throws IOException {
        byte[] bytes = zip("1.in", "in1", "2.in", "in2");
        DataPackageParser.ParsedPackage p =
                DataPackageParser.parse(new ByteArrayInputStream(bytes), false);
        assertEquals(2, p.caseCount());
    }

    @Test
    void 含交互器则自动识别为交互题且允许只有输入() throws IOException {
        // 仅 1.in（无 .out）+ interactor.cpp → 允许，且暴露交互器源码
        DataPackageParser.ParsedPackage p = parse(zip(
                "1.in", "42", "interactor.cpp", "int main(){return 0;}\n"));
        assertEquals(1, p.caseCount());
        assertTrue(p.hasInteractor());
        assertEquals("int main(){return 0;}\n",
                new String(p.getInteractor(), StandardCharsets.UTF_8));
    }

    @Test
    void 交互器允许一层子目录且大小写不敏感() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "1.in", "x", "src/Interactor.CC", "//ci\n"));
        assertTrue(p.hasInteractor());
        assertEquals(1, p.caseCount());
    }

    @Test
    void 重复交互器报错() {
        assertThrows(IllegalArgumentException.class, () -> parse(zip(
                "1.in", "x", "interactor.cpp", "a", "interactor.cc", "b")));
    }

    @Test
    void 交互器路径穿越拒绝() {
        assertThrows(IllegalArgumentException.class, () ->
                parse(zip("a/../interactor.cpp", "x")));
    }

    @Test
    void 无交互器且只有输入时提示交互器() throws IOException {
        // 回归：不含 interactor 且缺 .out → 400，且提示可改用数据包内 interactor.cpp
        byte[] bytes = zip("1.in", "x");
        IllegalArgumentException ex =
                assertThrows(IllegalArgumentException.class, () -> parse(bytes));
        assertTrue(ex.getMessage().contains("缺少输出文件"), ex.getMessage());
        assertTrue(ex.getMessage().contains("interactor"), ex.getMessage());
    }

    @Test
    void 序号重复报错() throws IOException {
        // "1.in" 与 "01.in" 规范后同为序号 1 → 重复
        byte[] bytes = zip("1.in", "a", "01.in", "b", "1.out", "o");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> parse(bytes));
        assertTrue(ex.getMessage().contains("重复"), ex.getMessage());

        // "2.out" 与 "2.ans" 规范后同为序号 2 的输出 → 重复
        byte[] dupOut = zip("2.in", "i", "2.out", "o", "2.ans", "a");
        assertThrows(IllegalArgumentException.class, () -> parse(dupOut));
    }

    @Test
    void 空包报错() {
        byte[] empty;
        try {
            empty = zip(new LinkedHashMap<>());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        assertThrows(IllegalArgumentException.class, () -> parse(empty));
    }

    @Test
    void 非法扩展名拒绝() {
        assertThrows(IllegalArgumentException.class, () -> {
            byte[] bytes = zip("readme.txt", "x");
            parse(bytes);
        });
    }

    @Test
    void zipSlip路径穿越拒绝() {
        assertThrows(IllegalArgumentException.class, () -> {
            byte[] bytes = zip("../evil.in", "x");
            parse(bytes);
        });
        assertThrows(IllegalArgumentException.class, () -> {
            byte[] bytes = zip("a/../../evil.in", "x");
            parse(bytes);
        });
    }

    @Test
    void 反斜杠与绝对路径拒绝() {
        assertThrows(IllegalArgumentException.class, () -> {
            byte[] bytes = zip("dir\\1.in", "x");
            parse(bytes);
        });
        assertThrows(IllegalArgumentException.class, () -> {
            byte[] bytes = zip("/1.in", "x");
            parse(bytes);
        });
    }

    @Test
    void 层级过深拒绝() {
        assertThrows(IllegalArgumentException.class, () -> {
            byte[] bytes = zip("a/b/1.in", "x");
            parse(bytes);
        });
    }

    @Test
    void 解析结果用例列表不可为空且索引正确() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "1.in", "in1", "1.out", "out1",
                "3.in", "in3", "3.out", "out3"));
        List<DataPackageParser.TestCase> cases = p.getCases();
        assertEquals(2, cases.size());
        assertEquals(1, cases.get(0).getIdx());
        assertEquals(3, cases.get(1).getIdx());
    }
}
