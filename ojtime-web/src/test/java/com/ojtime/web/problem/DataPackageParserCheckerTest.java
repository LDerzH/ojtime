package com.ojtime.web.problem;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DataPackageParser} 对「数据包内嵌 checker.cpp（阶段67）」的识别测试。
 *
 * <p>不依赖网络/DB/isolate，仅验证解析层的识别、大小写/子目录容错、大小上限与安全拒绝，
 * 以及「checker 不参与 in/out 配对（仍要求 N.out）」的语义。</p>
 */
class DataPackageParserCheckerTest {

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
    void 含checker则识别并暴露源码() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "1.in", "10", "1.out", "10",
                "checker.cpp", "#include \"testlib.h\"\nint main(){return 0;}\n"));
        assertEquals(1, p.caseCount());
        assertTrue(p.hasChecker());
        assertEquals("#include \"testlib.h\"\nint main(){return 0;}\n",
                new String(p.getCheckerSource(), StandardCharsets.UTF_8));
    }

    @Test
    void 无checker时hasChecker为false() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip("1.in", "1", "1.out", "1"));
        assertFalse(p.hasChecker());
    }

    @Test
    void checker允许一层子目录且大小写不敏感() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "1.in", "x", "1.out", "y", "src/Checker.CC", "//cc\n"));
        assertTrue(p.hasChecker());
        assertEquals(1, p.caseCount());
    }

    @Test
    void 重复checker报错() {
        assertThrows(IllegalArgumentException.class, () -> parse(zip(
                "1.in", "x", "1.out", "y", "checker.cpp", "a", "checker.cc", "b")));
    }

    @Test
    void checker路径穿越拒绝() {
        assertThrows(IllegalArgumentException.class, () ->
                parse(zip("a/../checker.cpp", "x")));
    }

    @Test
    void 含checker仍要求配套out() {
        // checker 不放松 in/out 配对：缺 1.out 仍 400
        assertThrows(IllegalArgumentException.class, () ->
                parse(zip("1.in", "x", "checker.cpp", "int main(){return 0;}\n")));
    }

    @Test
    void 交互器与checker可共存() throws IOException {
        DataPackageParser.ParsedPackage p = parse(zip(
                "1.in", "x", "src/interactor.cpp", "//i\n", "src/checker.cpp", "//c\n"));
        assertEquals(1, p.caseCount());
        assertTrue(p.hasInteractor());
        assertTrue(p.hasChecker());
    }
}
