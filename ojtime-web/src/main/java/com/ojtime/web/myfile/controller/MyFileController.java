package com.ojtime.web.myfile.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.myfile.dto.UserFilePageVO;
import com.ojtime.web.myfile.dto.UserFileQuotaVO;
import com.ojtime.web.myfile.dto.UserFileRenameRequest;
import com.ojtime.web.myfile.dto.UserFileUploadVO;
import com.ojtime.web.myfile.dto.UserFileVO;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.service.UserFilePreview;
import com.ojtime.web.myfile.service.UserFileService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 「我的文件」（136）本人接口 —— <b>登录即可</b>（不新增权限点，落 {@code anyRequest().authenticated()}）。
 *
 * <ul>
 *   <li>{@code POST   /api/my-files}                 上传（multipart {@code file}）</li>
 *   <li>{@code GET    /api/my-files}                 我的列表（分页 + 配额汇总）</li>
 *   <li>{@code GET    /api/my-files/quota}           已用 / 上限</li>
 *   <li>{@code PATCH  /api/my-files/{id}}            重命名</li>
 *   <li>{@code DELETE /api/my-files/{id}}            软删</li>
 *   <li>{@code GET    /api/my-files/{id}/download}   下载（<b>本人或管理员</b>；越权 403）</li>
 *   <li>{@code GET    /api/my-files/{id}/preview}    在线预览（138；<b>本人或管理员</b>；
 *       仅安全白名单 inline，非白名单 400）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/my-files")
public class MyFileController {

    private final UserFileService service;

    public MyFileController(UserFileService service) {
        this.service = service;
    }

    /** 上传文件。 */
    @PostMapping
    public ApiResult<UserFileUploadVO> upload(@RequestParam("file") MultipartFile file) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.upload(cu.id(), file));
    }

    /** 我的文件列表。 */
    @GetMapping
    public ApiResult<UserFilePageVO> list(@RequestParam(value = "page", defaultValue = "1") long page,
                                          @RequestParam(value = "size", defaultValue = "20") long size) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.page(cu.id(), page, size));
    }

    /** 配额（已用 / 上限）。 */
    @GetMapping("/quota")
    public ApiResult<UserFileQuotaVO> quota() {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.quota(cu.id()));
    }

    /** 重命名（仅展示名）。 */
    @PatchMapping("/{id}")
    public ApiResult<UserFileVO> rename(@PathVariable Long id,
                                        @RequestBody UserFileRenameRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        String name = req == null ? null : req.getFileName();
        return ApiResult.ok(service.rename(cu.id(), id, name));
    }

    public record ReferenceVisibilityRequest(boolean enabled) {}

    @PatchMapping("/{id}/reference-visibility")
    public ApiResult<Void> setReferenceVisibility(@PathVariable Long id,
                                                   @RequestBody ReferenceVisibilityRequest request) {
        service.setPublicReference(AuthUtils.requireUser().id(), id, request.enabled());
        return ApiResult.ok(null);
    }

    /** 软删。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        service.softDelete(cu.id(), id);
        return ApiResult.ok(null);
    }

    /**
     * 下载（<b>本人或管理员</b>）。响应固定：
     * {@code Content-Type: application/octet-stream}（不暴露真实类型）、
     * {@code Content-Disposition: attachment; filename*=UTF-8''<编码原名>}（<b>必须 attachment</b>）、
     * {@code X-Content-Type-Options: nosniff}、{@code Cache-Control: private, no-store}。
     */
    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        UserFile f = service.requireDownloadable(id, cu);
        byte[] bytes = service.loadBytes(f);
        return binaryResponse(f.getFileName(), bytes);
    }

    /**
     * 在线预览（<b>本人或管理员</b>，与 download 同权限口径；越权 403 / 不存在 404）。
     *
     * <p>仅对安全白名单类型（pdf / 图片 / txt / md / csv）返回 {@code inline}；
     * 其余类型（docx/xlsx/pptx/zip…）→ <b>400</b>「该类型暂不支持在线预览，请下载查看」
     * —— <b>绝不 inline 原文件</b>。保留 {@code nosniff}。</p>
     */
    @GetMapping("/{id}/preview")
    public ResponseEntity<byte[]> preview(@PathVariable Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        UserFile f = service.requireDownloadable(id, cu);
        byte[] bytes = service.loadBytes(f);
        return UserFilePreview.inlineResponse(f.getFileName(), f.getExt(), bytes);
    }

    /** 组装加固后的下载响应（上传/下载两端共用）。默认 application/octet-stream。 */
    public static ResponseEntity<byte[]> binaryResponse(String fileName, byte[] bytes) {
        return binaryResponse(fileName, bytes, null);
    }

    /**
     * 带 MIME 的下载响应。当 mime 为文本文类（text/*、json、xml、markdown、代码等）时带上 charset=UTF-8，
     * 避免中文注释被按本地编码（GBK）打开而乱码；其余类型保持 application/octet-stream 并 nosniff。
     */
    public static ResponseEntity<byte[]> binaryResponse(String fileName, byte[] bytes, String mime) {
        String name = fileName == null || fileName.isBlank() ? "download" : fileName;
        String disposition = "attachment; filename=\"" + UserFileService.asciiFallback(name) + "\""
                + "; filename*=UTF-8''" + UserFileService.rfc5987(name);
        HttpHeaders h = new HttpHeaders();
        MediaType ct = resolveDownloadContentType(mime);
        h.setContentType(ct);
        h.setContentLength(bytes.length);
        h.set(HttpHeaders.CONTENT_DISPOSITION, disposition);
        // 已知内容类型（非 octet-stream）就不加 nosniff（避免阻止 text/* 的 charset 解释）；未知类型仍 nosniff 防嗅探。
        if (ct == null || MediaType.APPLICATION_OCTET_STREAM.includes(ct)) {
            h.set("X-Content-Type-Options", "nosniff");
            if (ct == null) {
                h.setContentType(MediaType.APPLICATION_OCTET_STREAM);
            }
        }
        h.set(HttpHeaders.CACHE_CONTROL, "private, no-store");
        return ResponseEntity.ok().headers(h).body(bytes);
    }

    /** 把上传记录的 mime 转成下载用 Content-Type；文本类附加 charset=UTF-8；未知返回 null（下游用 octet-stream）。 */
    private static MediaType resolveDownloadContentType(String mime) {
        if (mime == null || mime.isBlank()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        String m = mime.trim().toLowerCase(java.util.Locale.ROOT);
        // 强制 UTF-8：本项目上传的一切文本均以 UTF-8 存储
        if (m.startsWith("text/") || m.contains("json") || m.contains("xml")
                || m.contains("javascript") || m.contains("x-sh") || m.contains("x-c++")
                || m.contains("markdown") || m.contains("yaml") || m.contains("csv")) {
            try {
                return MediaType.parseMediaType(m + ";charset=UTF-8");
            } catch (Exception e) {
                return new MediaType("text", "plain", java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        try {
            return MediaType.parseMediaType(m);
        } catch (Exception e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
