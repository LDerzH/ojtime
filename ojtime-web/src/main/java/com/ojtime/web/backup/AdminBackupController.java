package com.ojtime.web.backup;

import com.ojtime.web.backup.dto.BackupFileVO;
import com.ojtime.web.backup.dto.BackupResultVO;
import com.ojtime.web.backup.dto.BackupSummaryVO;
import com.ojtime.web.backup.dto.RestoreRequest;
import com.ojtime.web.common.ApiResult;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 备份 / 恢复管理接口（阶段100「便于网站管理」）。
 *
 * <p>挂在 {@code /api/admin/**} 下：SecurityConfig 已限制为「已登录 + 任意管理类权限点」；
 * 接口内部再校验管理员专属权限点 {@code system.backup}（由 {@link BackupService} 统一负责），
 * 其中恢复额外要求「仅站点所有者」。</p>
 */
@RestController
@RequestMapping("/api/admin/backup")
public class AdminBackupController {

    private final BackupService backupService;

    private final SiteBackupService siteBackupService;

    public AdminBackupController(BackupService backupService, SiteBackupService siteBackupService) {
        this.backupService = backupService;
        this.siteBackupService = siteBackupService;
    }

    @GetMapping("/site")
    public ApiResult<SiteBackupService.Status> siteStatus(@RequestParam(required = false) String rehearsal) {
        return ApiResult.ok(siteBackupService.status(rehearsal));
    }

    @PostMapping("/site")
    public ApiResult<Void> createSiteBackup() {
        siteBackupService.create();
        return ApiResult.ok(null);
    }

    @PutMapping("/site/schedule")
    public ApiResult<SiteBackupService.Schedule> updateSiteBackupSchedule(
            @RequestBody SiteBackupService.Schedule schedule) {
        return ApiResult.ok(siteBackupService.updateSchedule(schedule));
    }

    @PostMapping("/site/{name}/rehearse")
    public ApiResult<Void> rehearseSiteBackup(@PathVariable String name) {
        siteBackupService.rehearse(name);
        return ApiResult.ok(null);
    }

    // ------------------------------------------------------------------
    // 数据库备份
    // ------------------------------------------------------------------

    /** POST /api/admin/backup 一键备份。需 system.backup。 */
    @PostMapping
    public ApiResult<BackupResultVO> backup() {
        return ApiResult.ok(backupService.backup());
    }

    /** GET /api/admin/backup/list 备份文件列表。需 system.backup。 */
    @GetMapping("/list")
    public ApiResult<List<BackupFileVO>> list() {
        return ApiResult.ok(backupService.list());
    }

    /** GET /api/admin/backup/download/{name} 流式下载备份（校验文件名，防穿越）。需 system.backup。 */
    @GetMapping("/download/{name}")
    public void download(@PathVariable String name, HttpServletResponse response) throws IOException {
        Path p = backupService.resolveForDownload(name);
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + name + "\"");
        response.setContentLengthLong(Files.size(p));
        try (InputStream in = Files.newInputStream(p)) {
            in.transferTo(response.getOutputStream());
        }
    }

    /** DELETE /api/admin/backup/{name} 删除备份文件。需 system.backup。 */
    @DeleteMapping("/{name}")
    public ApiResult<Void> delete(@PathVariable String name) {
        backupService.delete(name);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/admin/backup/restore/{name} 恢复数据库（<b>危险</b>）。
     *
     * <p>需 system.backup + 仅站点所有者；请求体 {@code {confirm: "站点名"}} 做二次确认。</p>
     */
    @PostMapping("/restore/{name}")
    public ApiResult<BackupResultVO> restore(@PathVariable String name,
                                             @RequestBody(required = false) RestoreRequest req) {
        String confirm = req == null ? null : req.getConfirm();
        return ApiResult.ok(backupService.restore(name, confirm));
    }

    // ------------------------------------------------------------------
    // 文件数据备份
    // ------------------------------------------------------------------

    /**
     * POST /api/admin/backup/files 一键文件备份。需 system.backup。
     *
     * @param includeSubmissions 是否包含提交源码（默认 false）
     */
    @PostMapping("/files")
    public ApiResult<BackupResultVO> filesBackup(
            @RequestParam(defaultValue = "false") boolean includeSubmissions) {
        return ApiResult.ok(backupService.filesBackup(includeSubmissions));
    }

    /** GET /api/admin/backup/files/list 文件备份列表。需 system.backup。 */
    @GetMapping("/files/list")
    public ApiResult<List<BackupFileVO>> filesList() {
        return ApiResult.ok(backupService.filesList());
    }

    /** GET /api/admin/backup/files/summary 文件备份汇总（总占用等）。需 system.backup。 */
    @GetMapping("/files/summary")
    public ApiResult<BackupSummaryVO> filesSummary() {
        return ApiResult.ok(backupService.filesSummary());
    }

    /**
     * GET /api/admin/backup/files/download/{name} 下载文件备份（实时打包 tar.gz）。需 system.backup。
     *
     * <p>快照是目录，不能直接下载：此处实时 {@code tar -czf - <name>} 流式输出，
     * 不落盘临时文件。输出文件名带 {@code .tar.gz} 后缀。</p>
     */
    @GetMapping("/files/download/{name}")
    public void filesDownload(@PathVariable String name, HttpServletResponse response) throws IOException {
        Path dir = backupService.filesResolveForDownload(name);
        String downloadName = name + ".tar.gz";
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + downloadName + "\"");
        // 流式打包：工作目录 = 快照目录的父目录，打包快照目录本身（含目录名）
        ProcessBuilder pb = new ProcessBuilder(
                "tar", "-czf", "-", dir.getFileName().toString());
        pb.directory(dir.getParent().toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        try (InputStream in = process.getInputStream()) {
            in.transferTo(response.getOutputStream());
        } finally {
            process.destroy();
        }
    }

    /** DELETE /api/admin/backup/files/{name} 删除文件备份。需 system.backup。 */
    @DeleteMapping("/files/{name}")
    public ApiResult<Void> filesDelete(@PathVariable String name) {
        backupService.filesDelete(name);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/admin/backup/files/restore/{name} 恢复文件数据（<b>危险</b>）。
     *
     * <p>需 system.backup + 仅站点所有者；请求体 {@code {confirm: "站点名"}} 做二次确认。</p>
     */
    @PostMapping("/files/restore/{name}")
    public ApiResult<BackupResultVO> filesRestore(@PathVariable String name,
                                                   @RequestBody(required = false) RestoreRequest req) {
        String confirm = req == null ? null : req.getConfirm();
        return ApiResult.ok(backupService.filesRestore(name, confirm));
    }
}
