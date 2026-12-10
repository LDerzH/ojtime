package com.ojtime.web.myfile;

import com.ojtime.web.myfile.service.UserFilePreview;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UserFilePreview} 纯函数单测（138）：内联白名单判定 / 内容类型映射 / 头编码与加固。
 */
class UserFilePreviewTest {

    private static String reject(Runnable r) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, r::run);
        return ex.getMessage();
    }

    // ---------------- 白名单判定：可 inline ----------------

    @Test
    void 白名单类型可内联() {
        for (String e : new String[]{"pdf", "png", "jpg", "jpeg", "gif", "webp", "bmp", "txt", "md", "csv"}) {
            assertTrue(UserFilePreview.canInline(e), e + " 应可内联");
        }
    }

    @Test
    void 大小写不敏感() {
        assertTrue(UserFilePreview.canInline("PDF"));
        assertTrue(UserFilePreview.canInline("JpG"));
        assertTrue(UserFilePreview.canInline("Txt"));
    }

    // ---------------- 白名单判定：拒绝 ----------------

    @Test
    void office与压缩包不内联() {
        for (String e : new String[]{"doc", "docx", "xls", "xlsx", "ppt", "pptx", "zip", "7z", "rar"}) {
            assertFalse(UserFilePreview.canInline(e), e + " 不应内联");
        }
    }

    @Test
    void 绝不内联html_svg_xml_js_css() {
        for (String e : new String[]{"html", "htm", "svg", "xml", "js", "mjs", "css"}) {
            assertFalse(UserFilePreview.canInline(e), e + " 绝不内联");
            assertTrue(UserFilePreview.NEVER_INLINE_EXT.contains(e));
        }
    }

    @Test
    void 代码类不内联() {
        for (String e : new String[]{"cpp", "c", "java", "py", "ts", "json"}) {
            assertFalse(UserFilePreview.canInline(e), e + " 不应内联");
        }
    }

    @Test
    void 空值与未知类型不内联() {
        assertFalse(UserFilePreview.canInline(null));
        assertFalse(UserFilePreview.canInline(""));
        assertFalse(UserFilePreview.canInline("   "));
        assertFalse(UserFilePreview.canInline("exe"));
        assertFalse(UserFilePreview.canInline("unknown"));
    }

    // ---------------- 内容类型 ----------------

    @Test
    void 内容类型映射正确() {
        assertEquals("application/pdf", UserFilePreview.contentType("pdf"));
        assertEquals("image/png", UserFilePreview.contentType("png"));
        assertEquals("image/jpeg", UserFilePreview.contentType("jpg"));
        assertEquals("image/jpeg", UserFilePreview.contentType("jpeg"));
        assertEquals("image/gif", UserFilePreview.contentType("gif"));
        assertEquals("image/webp", UserFilePreview.contentType("webp"));
        assertEquals("image/bmp", UserFilePreview.contentType("bmp"));
        assertEquals("text/plain; charset=utf-8", UserFilePreview.contentType("txt"));
        assertEquals("text/plain; charset=utf-8", UserFilePreview.contentType("md"));
        assertEquals("text/plain; charset=utf-8", UserFilePreview.contentType("csv"));
    }

    @Test
    void 内容类型大小写不敏感() {
        assertEquals("application/pdf", UserFilePreview.contentType("PDF"));
        assertEquals("image/png", UserFilePreview.contentType("PNG"));
    }

    @Test
    void 非白名单内容类型拒绝() {
        for (String e : new String[]{"docx", "xlsx", "pptx", "zip", "html", "svg", "xml", null, ""}) {
            String msg = reject(() -> UserFilePreview.contentType(e));
            assertTrue(msg.contains("暂不支持在线预览"), e + " 应拒绝内联");
        }
    }

    // ---------------- Content-Disposition 编码 ----------------

    @Test
    void disposition区分inline与attachment() {
        assertTrue(UserFilePreview.disposition("a.pdf", true).startsWith("inline;"));
        assertTrue(UserFilePreview.disposition("a.pdf", false).startsWith("attachment;"));
    }

    @Test
    void disposition含ascii兜底与rfc5987双写() {
        String d = UserFilePreview.disposition("中文 报告.pdf", true);
        assertTrue(d.contains("filename=\""), "应含 ASCII 兜底 filename");
        assertTrue(d.contains("filename*=UTF-8''"), "应含 filename* RFC5987 编码");
        // 中文必须被百分号编码（%E4...），ASCII 兜底里不出现裸中文
        assertTrue(d.contains("%E4"), "中文应被百分号编码");
    }

    @Test
    void disposition防头注入_引号被兜底() {
        String d = UserFilePreview.disposition("evil\"; attachment; x=\".pdf", true);
        // ASCII 兜底文件名内不得有裸引号（原引号被替换为 _），且不得含 CR/LF
        int p = d.indexOf("filename=\"") + "filename=\"".length();
        int q = d.indexOf('"', p);
        String inner = d.substring(p, q);
        assertFalse(inner.contains("\""), "文件名内不得有裸引号: " + inner);
        assertFalse(inner.contains("\n") || inner.contains("\r"), "文件名内不得有换行: " + inner);
        assertFalse(d.contains("\n") || d.contains("\r"), "Content-Disposition 不得含换行");
    }

    @Test
    void disposition空文件名有兜底() {
        assertTrue(UserFilePreview.disposition(null, true).contains("filename=\"preview\""));
        assertTrue(UserFilePreview.disposition("   ", true).contains("filename=\"preview\""));
    }

    // ---------------- inlineResponse 加固 ----------------

    @Test
    void inlineResponse头正确且加固() {
        byte[] body = new byte[]{1, 2, 3};
        ResponseEntity<byte[]> r = UserFilePreview.inlineResponse("x.pdf", "pdf", body);
        assertEquals(200, r.getStatusCode().value());
        HttpHeaders h = r.getHeaders();
        assertEquals(MediaType.APPLICATION_PDF, h.getContentType());
        assertTrue(h.getFirst(HttpHeaders.CONTENT_DISPOSITION).startsWith("inline;"));
        assertEquals("nosniff", h.getFirst("X-Content-Type-Options"));
        assertEquals("private, no-store", h.getFirst(HttpHeaders.CACHE_CONTROL));
        assertEquals(3, h.getContentLength());
        assertEquals(3, r.getBody().length);
    }

    @Test
    void inlineResponse对非白名单抛异常() {
        String msg = reject(() -> UserFilePreview.inlineResponse("x.docx", "docx", new byte[]{1}));
        assertTrue(msg.contains("暂不支持在线预览"));
    }
}
