package com.ojtime.web.file.controller;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.file.dto.FileObjectPageVO;
import com.ojtime.web.file.dto.FileRefVO;
import com.ojtime.web.file.service.FileRefService;
import com.ojtime.web.file.service.FileService;

import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端文件接口（135，{@code file.manage} 管理员专属）。
 *
 * <ul>
 *   <li>{@code GET /api/admin/files?page&size&scope&unreferenced} —— 分页列表（排除已软删；137 加
 *       {@code unreferenced=true} 只看孤儿图，每项 {@code refCount} 实时计算）</li>
 *   <li>{@code GET /api/admin/files/{id}/refs} —— <b>137 新增</b>：该图被哪些内容引用（实时反查）</li>
 *   <li>{@code DELETE /api/admin/files/{id}} —— 软删（不物理删，防线上裂图）</li>
 * </ul>
 *
 * <p>URL 层由 SecurityConfig 的 {@code /api/admin/**} 闸门覆盖，本类再做权限点精确校验。</p>
 */
@RestController
@RequestMapping("/api/admin/files")
public class AdminFileController {

    private final FileService fileService;
    private final FileRefService fileRefService;

    public AdminFileController(FileService fileService, FileRefService fileRefService) {
        this.fileService = fileService;
        this.fileRefService = fileRefService;
    }

    /** 文件列表（分页 + scope 过滤 + 是否被引用过滤）。 */
    @GetMapping
    public ApiResult<FileObjectPageVO> list(@RequestParam(value = "page", defaultValue = "1") long page,
                                            @RequestParam(value = "size", defaultValue = "20") long size,
                                            @RequestParam(value = "scope", required = false) String scope,
                                            @RequestParam(value = "unreferenced", required = false) Boolean unreferenced) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        return ApiResult.ok(fileService.adminPage(page, size, scope, unreferenced));
    }

    /** 该图被哪些内容引用（137 实时反查，不建引用表）。 */
    @GetMapping("/{id}/refs")
    public ApiResult<List<FileRefVO>> refs(@PathVariable Long id) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        fileService.requireById(id);
        return ApiResult.ok(fileRefService.refsFor(id));
    }

    /** 软删文件。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        PermissionService.require(PermKeys.FILE_MANAGE, "无权限管理文件");
        fileService.softDelete(id);
        return ApiResult.ok(null);
    }
}
