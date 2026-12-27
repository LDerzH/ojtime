package com.ojtime.web.file.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.UnauthorizedException;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.file.config.FileSettings;
import com.ojtime.web.file.dto.FileUploadVO;
import com.ojtime.web.file.entity.FileObject;
import com.ojtime.web.file.service.FileService;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 通用文件 / 图床接口（135）。
 *
 * <ul>
 *   <li>{@code POST /api/files} —— 上传（登录 + {@code file.upload}），multipart {@code file} + 可选 {@code scope}</li>
 *   <li>{@code GET /api/files/{id}} —— 读取（默认公开，见 {@code file.publicRead}）；带 ETag / nosniff / 长缓存</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;
    private final FileSettings fileSettings;
    private final SystemSettingService settingService;

    public FileController(FileService fileService, FileSettings fileSettings,
                          SystemSettingService settingService) {
        this.fileService = fileService;
        this.fileSettings = fileSettings;
        this.settingService = settingService;
    }

    /** 上传文件（图片）。 */
    @PostMapping
    public ApiResult<FileUploadVO> upload(@RequestParam("file") MultipartFile file,
                                          @RequestParam(value = "scope", required = false) String scope) {
        CurrentUser cu = PermissionService.require(PermKeys.FILE_UPLOAD, "无权限上传文件");
        return ApiResult.ok(fileService.upload(cu.id(), file, scope));
    }

    /**
     * 读取文件（默认公开）。响应固定带：
     * {@code Content-Type}（重编码后的真实类型）、{@code ETag}（= hash）、长缓存、
     * {@code X-Content-Type-Options: nosniff}、{@code Content-Disposition: inline}。
     *
     * <p>{@code file.publicRead=false} 时需登录（否则 401）。</p>
     */
    @GetMapping("/{id}")
    public ResponseEntity<byte[]> get(@PathVariable Long id) {
        if (!fileSettings.publicRead()
                && AuthUtils.currentUser() == null
                && !settingService.isSiteLogoFile(id)) {
            throw new UnauthorizedException("未登录或 token 失效");
        }
        FileObject fo = fileService.requireById(id);
        byte[] bytes = fileService.loadBytes(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(fo.getMime()))
                .eTag(fo.getHash())
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=604800, immutable")
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(bytes);
    }
}
