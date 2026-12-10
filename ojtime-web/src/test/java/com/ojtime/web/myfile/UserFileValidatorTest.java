package com.ojtime.web.myfile;

import com.ojtime.web.myfile.service.UserFileValidator;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UserFileValidator} 纯函数单测（136）：文件名清洗 / 白名单 / 黑名单 / 双扩展名 / 魔数 / MIME。
 */
class UserFileValidatorTest {

    private static final Set<String> ALLOWED = Set.of(
            "pdf", "zip", "docx", "txt", "md", "cpp", "java", "json", "csv", "7z", "rar", "xlsx");

    private static void ok(Runnable r) {
        r.run();
    }

    private static String reject(Runnable r) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, r::run);
        return ex.getMessage();
    }

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            b[i] = (byte) v[i];
        }
        return b;
    }

    // ---------------- 文件名 ----------------

    @Test
    void 正常文件名通过() {
        assertEquals("report.pdf", UserFileValidator.sanitizeFileName("report.pdf"));
        assertEquals("我的代码.cpp", UserFileValidator.sanitizeFileName("  我的代码.cpp  "));
    }

    @Test
    void 拒绝路径分隔符() {
        assertTrue(reject(() -> UserFileValidator.sanitizeFileName("a/b.pdf")).contains("路径分隔符"));
        assertTrue(reject(() -> UserFileValidator.sanitizeFileName("a\\b.pdf")).contains("路径分隔符"));
        assertTrue(reject(() -> UserFileValidator.sanitizeFileName("..\\..\\etc\\passwd")).contains("路径分隔符"));
    }

    @Test
    void 拒绝空字节() {
        assertTrue(reject(() -> UserFileValidator.sanitizeFileName("a\u0000b.pdf")).contains("空字节"));
    }

    @Test
    void 拒绝空与隐藏名() {
        assertThrows(IllegalArgumentException.class, () -> UserFileValidator.sanitizeFileName(null));
        assertThrows(IllegalArgumentException.class, () -> UserFileValidator.sanitizeFileName("   "));
        assertTrue(reject(() -> UserFileValidator.sanitizeFileName(".hidden")).contains("点开头"));
        assertThrows(IllegalArgumentException.class, () -> UserFileValidator.sanitizeFileName(".."));
    }

    // ---------------- 扩展名 ----------------

    @Test
    void 取扩展名() {
        assertEquals("pdf", UserFileValidator.extOf("a.PDF"));
        assertEquals("cpp", UserFileValidator.extOf("main.cpp"));
        assertThrows(IllegalArgumentException.class, () -> UserFileValidator.extOf("noext"));
        assertThrows(IllegalArgumentException.class, () -> UserFileValidator.extOf("trailing."));
    }

    @Test
    void 危险扩展名被拒() {
        for (String e : new String[]{"exe", "sh", "bat", "cmd", "msi", "dll", "so", "jar", "php", "jsp"}) {
            assertTrue(reject(() -> UserFileValidator.requireNotDangerousExt(e)).contains("不允许上传"), e);
        }
        ok(() -> UserFileValidator.requireNotDangerousExt("pdf"));
    }

    @Test
    void 白名单外被拒() {
        assertTrue(reject(() -> UserFileValidator.requireAllowedExt("abc", ALLOWED)).contains("不支持"));
        assertEquals("pdf", UserFileValidator.extOfLenient("X.PDF"));
        ok(() -> UserFileValidator.requireAllowedExt("pdf", ALLOWED));
    }

    @Test
    void 双扩展名被拒() {
        for (String n : new String[]{"evil.php.pdf", "x.exe.png", "a.jsp.txt", "b.jsp.pdf"}) {
            assertTrue(reject(() -> UserFileValidator.requireNoDangerousSegment(n)).contains("双扩展名"), n);
        }
        // 正常多点文件名不误伤（中间段为 1~2 字符或名词）
        ok(() -> UserFileValidator.requireNoDangerousSegment("my.report.v2.pdf"));
        ok(() -> UserFileValidator.requireNoDangerousSegment("a.pdf"));
        ok(() -> UserFileValidator.requireNoDangerousSegment("v2.final.pdf"));
    }

    // ---------------- 魔数 ----------------

    @Test
    void PDF魔数校验() {
        ok(() -> UserFileValidator.sniffMagic("pdf", "%PDF-1.7\n...".getBytes(StandardCharsets.ISO_8859_1)));
        assertTrue(reject(() -> UserFileValidator.sniffMagic("pdf", bytes(0x50, 0x4B, 0x03, 0x04)))
                .contains("内容与扩展名不符"));
    }

    @Test
    void ZIP族魔数校验() {
        ok(() -> UserFileValidator.sniffMagic("zip", bytes(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)));
        ok(() -> UserFileValidator.sniffMagic("docx", bytes(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)));
        ok(() -> UserFileValidator.sniffMagic("xlsx", bytes(0x50, 0x4B, 0x05, 0x06)));
        assertTrue(reject(() -> UserFileValidator.sniffMagic("zip", "%PDF".getBytes(StandardCharsets.ISO_8859_1)))
                .contains("内容与扩展名不符"));
    }

    @Test
    void OLE2与压缩族魔数校验() {
        ok(() -> UserFileValidator.sniffMagic("doc", bytes(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)));
        ok(() -> UserFileValidator.sniffMagic("7z", bytes(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C)));
        ok(() -> UserFileValidator.sniffMagic("rar", bytes(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)));
        assertTrue(reject(() -> UserFileValidator.sniffMagic("rar", bytes(0x50, 0x4B, 0x03, 0x04)))
                .contains("内容与扩展名不符"));
    }

    @Test
    void 文本类允许无魔数但拒绝二进制() {
        ok(() -> UserFileValidator.sniffMagic("txt", "hello world".getBytes(StandardCharsets.UTF_8)));
        ok(() -> UserFileValidator.sniffMagic("cpp", "#include <bits/stdc++.h>".getBytes(StandardCharsets.UTF_8)));
        // 文本扩展名但内容是 PE（MZ）→ 拒
        assertTrue(reject(() -> UserFileValidator.sniffMagic("txt", bytes(0x4D, 0x5A, 0x90, 0x00)))
                .contains("内容与扩展名不符"));
        // 文本扩展名但含 NUL → 拒
        assertTrue(reject(() -> UserFileValidator.sniffMagic("md", bytes(0x68, 0x69, 0x00, 0x00)))
                .contains("二进制内容"));
        // ELF
        assertTrue(reject(() -> UserFileValidator.sniffMagic("csv", bytes(0x7F, 0x45, 0x4C, 0x46)))
                .contains("内容与扩展名不符"));
    }

    @Test
    void 图片族魔数校验138() {
        ok(() -> UserFileValidator.sniffMagic("png",
                bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00)));
        ok(() -> UserFileValidator.sniffMagic("jpg", bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10)));
        ok(() -> UserFileValidator.sniffMagic("jpeg", bytes(0xFF, 0xD8, 0xFF, 0xE1)));
        ok(() -> UserFileValidator.sniffMagic("gif", "GIF89a".getBytes(StandardCharsets.ISO_8859_1)));
        ok(() -> UserFileValidator.sniffMagic("gif", "GIF87a".getBytes(StandardCharsets.ISO_8859_1)));
        ok(() -> UserFileValidator.sniffMagic("bmp", bytes(0x42, 0x4D, 0x36, 0x00)));
        ok(() -> UserFileValidator.sniffMagic("webp", bytes(0x52, 0x49, 0x46, 0x46, 0x20, 0x00, 0x00, 0x00,
                0x57, 0x45, 0x42, 0x50)));
        // 与扩展名不符 → 拒
        assertTrue(reject(() -> UserFileValidator.sniffMagic("png", bytes(0x50, 0x4B, 0x03, 0x04)))
                .contains("内容与扩展名不符"));
        assertTrue(reject(() -> UserFileValidator.sniffMagic("jpg", bytes(0x89, 0x50, 0x4E, 0x47)))
                .contains("内容与扩展名不符"));
        // WebP：RIFF 但不是 WEBP（如 WAV）→ 拒
        assertTrue(reject(() -> UserFileValidator.sniffMagic("webp", bytes(0x52, 0x49, 0x46, 0x46, 0x20, 0x00, 0x00, 0x00,
                0x57, 0x41, 0x56, 0x45))).contains("内容与扩展名不符"));
    }

    @Test
    void 默认白名单含图片138() {
        Set<String> allowed = Set.of(UserFileValidator.DEFAULT_ALLOWED_EXT.split(","));
        for (String e : new String[]{"png", "jpg", "jpeg", "gif", "webp", "bmp"}) {
            assertTrue(allowed.contains(e), "默认白名单应含 " + e);
        }
    }

    @Test
    void MIME猜测() {
        assertEquals("application/pdf", UserFileValidator.guessMime("pdf"));
        assertEquals("application/zip", UserFileValidator.guessMime("zip"));
        assertEquals("text/x-c++", UserFileValidator.guessMime("cpp"));
        assertEquals("image/png", UserFileValidator.guessMime("png"));
        assertEquals("image/jpeg", UserFileValidator.guessMime("jpg"));
        assertEquals("application/octet-stream", UserFileValidator.guessMime("unknownzz"));
    }
}
