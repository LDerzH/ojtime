package com.ojtime.web.file;

import com.ojtime.web.file.service.ImageCodec;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ImageCodec} 安全单测（135）：魔数嗅探 / 重编码 / polyglot 击杀 / EXIF 剥离 / 解码炸弹。
 */
class ImageCodecTest {

    private static final long MAX_PIXELS = 40_000_000L;

    static byte[] fixture(String name) throws Exception {
        try (InputStream in = ImageCodecTest.class.getResourceAsStream("/file-fixtures/" + name)) {
            assertNotNull(in, "缺少夹具: " + name);
            return in.readAllBytes();
        }
    }

    // ---------------- 魔数嗅探 ----------------

    @Test
    void 魔数嗅探四种格式正确() throws Exception {
        assertEquals(ImageCodec.Kind.PNG, ImageCodec.sniff(fixture("png-4x3.png")));
        assertEquals(ImageCodec.Kind.JPEG, ImageCodec.sniff(fixture("jpg-5x2.jpg")));
        assertEquals(ImageCodec.Kind.GIF, ImageCodec.sniff(fixture("gif-3x3.gif")));
        assertEquals(ImageCodec.Kind.WEBP, ImageCodec.sniff(fixture("webp-6x4.webp")));
    }

    @Test
    void 扩展名伪装与SVG与垃圾字节一律嗅探失败() throws Exception {
        assertNull(ImageCodec.sniff(fixture("fake.png")), "zip 改名 .png 不应被识别为图片");
        assertNull(ImageCodec.sniff(fixture("evil.svg")), "SVG 必须被拒");
        assertNull(ImageCodec.sniff("<?php echo 1; ?>".getBytes(StandardCharsets.UTF_8)));
        assertNull(ImageCodec.sniff(new byte[0]));
        assertNull(ImageCodec.sniff(null));
    }

    // ---------------- 重编码：宽高正确 ----------------

    @Test
    void 重编码PNG保留alpha且宽高正确() throws Exception {
        byte[] raw = fixture("png-4x3.png");
        ImageCodec.Decoded d = ImageCodec.reencode(raw, ImageCodec.Kind.PNG, MAX_PIXELS);
        assertEquals("png", d.ext());
        assertEquals("image/png", d.mime());
        assertEquals(4, d.width());
        assertEquals(3, d.height());
        // 产物是全新 PNG（字节与原始不同）
        assertTrue(d.bytes().length > 8);
        assertEquals((byte) 0x89, d.bytes()[0]);
        assertEquals((byte) 0x50, d.bytes()[1]);
    }

    @Test
    void 重编码JPG宽高正确() throws Exception {
        ImageCodec.Decoded d = ImageCodec.reencode(fixture("jpg-5x2.jpg"), ImageCodec.Kind.JPEG, MAX_PIXELS);
        assertEquals("jpg", d.ext());
        assertEquals("image/jpeg", d.mime());
        assertEquals(5, d.width());
        assertEquals(2, d.height());
    }

    @Test
    void 重编码GIF宽高正确() throws Exception {
        ImageCodec.Decoded d = ImageCodec.reencode(fixture("gif-3x3.gif"), ImageCodec.Kind.GIF, MAX_PIXELS);
        assertEquals("gif", d.ext());
        assertEquals("image/gif", d.mime());
        assertEquals(3, d.width());
        assertEquals(3, d.height());
    }

    @Test
    void 重编码WEBP无写入器时转PNG且宽高正确() throws Exception {
        ImageCodec.Decoded d = ImageCodec.reencode(fixture("webp-6x4.webp"), ImageCodec.Kind.WEBP, MAX_PIXELS);
        assertEquals("png", d.ext(), "Java 无 WebP 写入器，应转 PNG");
        assertEquals("image/png", d.mime());
        assertEquals(6, d.width());
        assertEquals(4, d.height());
    }

    // ---------------- polyglot / EXIF ----------------

    @Test
    void polyglot图片马被重编码击杀() throws Exception {
        byte[] raw = fixture("polyglot.jpg");
        // 原始字节确实含 PHP 代码
        assertTrue(containsAscii(raw, "<?php"), "夹具本身应含 PHP 代码");
        ImageCodec.Decoded d = ImageCodec.reencode(raw, ImageCodec.Kind.JPEG, MAX_PIXELS);
        assertEquals(5, d.width());
        assertEquals(2, d.height());
        // 落盘字节 = 我方重编码产物 → 尾部 PHP 被物理摧毁
        assertTrue(!containsAscii(d.bytes(), "<?php"), "重编码后不应残留 <?php");
        assertTrue(!containsAscii(d.bytes(), "system("), "重编码后不应残留可执行代码");
    }

    @Test
    void EXIF元数据被重编码剥离() throws Exception {
        byte[] raw = fixture("exif-gps.jpg");
        assertTrue(containsAscii(raw, "GPSMARKER135"), "夹具本身应含 EXIF 标记");
        ImageCodec.Decoded d = ImageCodec.reencode(raw, ImageCodec.Kind.JPEG, MAX_PIXELS);
        assertTrue(!containsAscii(d.bytes(), "GPSMARKER135"), "重编码后 EXIF/GPS 应被剥离");
        assertTrue(!containsAscii(d.bytes(), "Exif"), "重编码后不应残留 Exif 段");
    }

    // ---------------- 解码炸弹 ----------------

    @Test
    void 解码炸弹超像素被拒() throws Exception {
        byte[] raw = fixture("bomb-30000x30000.png");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> ImageCodec.reencode(raw, ImageCodec.Kind.PNG, MAX_PIXELS));
        assertTrue(ex.getMessage().contains("像素过大"), "应提示像素过大，实际: " + ex.getMessage());
    }

    @Test
    void 极端maxPixels为0时不限制() throws Exception {
        // 仅验证不因像素检查误伤正常小图
        ImageCodec.Decoded d = ImageCodec.reencode(fixture("png-4x3.png"), ImageCodec.Kind.PNG, 0);
        assertEquals(4, d.width());
    }

    @Test
    void 损坏图片重编码抛400() {
        byte[] broken = "this is not an image".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class,
                () -> ImageCodec.reencode(broken, ImageCodec.Kind.JPEG, MAX_PIXELS));
    }

    @Test
    void 空入参重编码抛400() {
        assertThrows(IllegalArgumentException.class,
                () -> ImageCodec.reencode(new byte[0], ImageCodec.Kind.PNG, MAX_PIXELS));
        assertThrows(IllegalArgumentException.class,
                () -> ImageCodec.reencode(null, ImageCodec.Kind.PNG, MAX_PIXELS));
    }

    private static boolean containsAscii(byte[] haystack, String needle) {
        byte[] n = needle.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = 0; i + n.length <= haystack.length; i++) {
            for (int j = 0; j < n.length; j++) {
                if (haystack[i + j] != n[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
