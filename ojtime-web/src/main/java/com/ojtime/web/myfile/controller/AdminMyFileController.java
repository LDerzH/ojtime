package com.ojtime.web.myfile.controller;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.myfile.dto.AdminUserFilePageVO;
import com.ojtime.web.myfile.dto.UserFileShareVO;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.service.AdminUserFileService;
import com.ojtime.web.myfile.service.UserFilePreview;
import com.ojtime.web.myfile.service.UserFileService;
import com.ojtime.web.myfile.service.UserFileShareService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 「我的文件」管理端接口（136，{@code file.manage} 管理员专属；复用 135 已迁移的管理员权限点）。
 *
 * <ul>
 *   <li>{@code GET    /api/admin/my-files?ownerId&owner&shared&page&size} —— 任意用户文件列表
 *       （137：按上传者用户名/id、有无分享筛选；返回上传者信息 + 分享数 + 总量汇总）</li>
 *   <li>{@code GET    /api/admin/my-files/{id}/download}     —— 下载（附件、octet-stream）</li>
 *   <li>{@code GET    /api/admin/my-files/{id}/preview}      —— <b>138 新增</b>：在线预览
 *       （仅安全白名单 inline；非白名单 400）</li>
 *   <li>{@code DELETE /api/admin/my-files/{id}}              —— 软删</li>
 *   <li>{@code GET    /api/admin/my-files/{id}/shares}       —— <b>137 新增</b>：该文件的分享列表</li>
 * </ul>
 *
 * <p>URL 层由 {@code SecurityConfig} 的 {@code /api/admin/**} 闸门覆盖，本类再做权限点精确校验。</p>
 */
@RestController
@RequestMapping("/api/admin/my-files")
public class AdminMyFileController {

    private final UserFileService service;
    private final AdminUserFileService adminListService;
    private final UserFileShareService shareService;

    public AdminMyFileController(UserFileService service,
                                 AdminUserFileService adminListService,
                                 UserFileShareService shareService) {
        this.service = service;
        this.adminListService = adminListService;
        this.shareService = shareService;
    }

    /** 任意用户文件列表（ownerId / owner 为空则全部；shared 为有无分享筛选）。 */
    @GetMapping
    public ApiResult<AdminUserFilePageVO> list(@RequestParam(value = "ownerId", required = false) Long ownerId,
                                               @RequestParam(value = "owner", required = false) String owner,
                                               @RequestParam(value = "shared", required = false) Boolean shared,
                                               @RequestParam(value = "page", defaultValue = "1") long page,
                                               @RequestParam(value = "size", defaultValue = "20") long size) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        return ApiResult.ok(adminListService.page(ownerId, owner, shared, page, size));
    }

    /** 该文件的分享列表（137）。 */
    @GetMapping("/{id}/shares")
    public ApiResult<List<UserFileShareVO>> shares(@PathVariable Long id) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        return ApiResult.ok(shareService.adminListByFile(id));
    }

    /** 下载任意文件（附件、octet-stream、nosniff）。 */
    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long id) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        UserFile f = service.requireAny(id);
        byte[] bytes = service.loadBytes(f);
        return MyFileController.binaryResponse(f.getFileName(), bytes);
    }

    /** 在线预览任意文件（138；与 download 同权限；仅安全白名单 inline，非白名单 400）。 */
    @GetMapping("/{id}/preview")
    public ResponseEntity<byte[]> preview(@PathVariable Long id) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        UserFile f = service.requireAny(id);
        byte[] bytes = service.loadBytes(f);
        return UserFilePreview.inlineResponse(f.getFileName(), f.getExt(), bytes);
    }

    /** 软删任意文件。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        service.adminDelete(id);
        return ApiResult.ok(null);
    }
}
