package com.ojtime.web.myfile.service;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Locale;
import java.util.Set;

/**
 * 「我的文件」在线预览（138）—— <b>纯函数</b>，无 Spring 上下文 / 无 IO，便于单测。
 *
 * <p>安全核心：只有<b>安全白名单</b>类型才允许 {@code Content-Disposition: inline}。</p>
 * <ul>
 *   <li>可内联：{@code pdf / png / jpg / jpeg / gif / webp / bmp / txt / md / csv}</li>
 *   <li>其余（docx/xlsx/pptx/zip/代码…）→ {@link #contentType(String)} 抛
 *       {@link IllegalArgumentException} → 全局异常处理成 <b>400</b>（不 inline 原文件）</li>
 *   <li><b>绝不</b>内联 {@code html / htm / svg / xml / js / css}（XSS 风险；不在白名单）</li>
 * </ul>
 *
 * <p>所有响应都带 {@code X-Content-Type-Options: nosniff} 与
 * {@code Cache-Control: private, no-store}；文件名用 ASCII 兜底 + {@code filename*=UTF-8''} 双写，避免头注入。</p>
 */
public final class UserFilePreview {

    private UserFilePreview() {
    }

    /** 允许【内联预览】的安全扩展名（小写）。 */
    public static final Set<String> INLINE_EXT = Set.of(
            "pdf", "png", "jpg", "jpeg", "gif", "webp", "bmp", "txt", "md", "csv");

    /** 明确禁止内联的扩展名（用于文案 / 测试断言；实质由白名单兜底）。 */
    public static final Set<String> NEVER_INLINE_EXT = Set.of(
            "html", "htm", "svg", "xml", "js", "mjs", "css",
            "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "zip", "7z", "rar");

    /** 是否允许内联预览（大小写不敏感；null / 空白 → false）。 */
    public static boolean canInline(String ext) {
        return ext != null && INLINE_EXT.contains(ext.toLowerCase(Locale.ROOT));
    }

    /**
     * 内联预览使用的真实 {@code Content-Type}。
     *
     * @throws IllegalArgumentException 非白名单类型（→ HTTP 400）
     */
    public static String contentType(String ext) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        return switch (e) {
            case "pdf" -> "application/pdf";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            case "txt", "md", "csv" -> "text/plain; charset=utf-8";
            default -> throw new IllegalArgumentException("该类型暂不支持在线预览，请下载查看");
        };
    }

    /**
     * 组装 {@code Content-Disposition}。
     *
     * @param inline true → {@code inline}（预览）；false → {@code attachment}（下载）
     */
    public static String disposition(String fileName, boolean inline) {
        String name = fileName == null || fileName.isBlank() ? "preview" : fileName;
        return (inline ? "inline" : "attachment")
                + "; filename=\"" + UserFileService.asciiFallback(name) + "\""
                + "; filename*=UTF-8''" + UserFileService.rfc5987(name);
    }

    /**
     * 内联预览响应：真实类型 + {@code inline} + {@code nosniff} + {@code private, no-store}。
     *
     * @throws IllegalArgumentException 非白名单类型（→ HTTP 400，绝不 inline 原文件）
     */
    public static ResponseEntity<byte[]> inlineResponse(String fileName, String ext, byte[] bytes) {
        String ct = contentType(ext);
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.parseMediaType(ct));
        h.setContentLength(bytes.length);
        h.set(HttpHeaders.CONTENT_DISPOSITION, disposition(fileName, true));
        h.set("X-Content-Type-Options", "nosniff");
        h.set(HttpHeaders.CACHE_CONTROL, "private, no-store");
        return ResponseEntity.ok().headers(h).body(bytes);
    }
}
