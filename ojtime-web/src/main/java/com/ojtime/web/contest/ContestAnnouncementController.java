package com.ojtime.web.contest;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.contest.dto.ContestAnnouncementVO;
import com.ojtime.web.contest.dto.ContestFileVO;
import com.ojtime.web.contest.entity.ContestFile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 比赛公告 + 比赛文件接口。
 *
 * <p>读取（参赛者）：</p>
 * <ul>
 *   <li>{@code GET /api/contests/{id}/announcements}</li>
 *   <li>{@code GET /api/contests/{id}/files}</li>
 *   <li>{@code GET /api/contests/{id}/files/{fileId}/download}</li>
 * </ul>
 *
 * <p>管理（管理员 / 比赛负责人）：</p>
 * <ul>
 *   <li>{@code POST /api/contests/{id}/announcements}</li>
 *   <li>{@code DELETE /api/contests/{id}/announcements/{annId}}</li>
 *   <li>{@code POST /api/contests/{id}/files}（multipart）</li>
 *   <li>{@code DELETE /api/contests/{id}/files/{fileId}}</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/contests/{contestId}")
public class ContestAnnouncementController {

    private final ContestAnnouncementService service;

    public ContestAnnouncementController(ContestAnnouncementService service) {
        this.service = service;
    }

    // ---------------- 公告 ----------------

    @GetMapping("/announcements")
    public ApiResult<List<ContestAnnouncementVO>> listAnnouncements(@PathVariable Long contestId) {
        return ApiResult.ok(service.listAnnouncements(contestId));
    }

    /**
     * 发布公告。
     *
     * <p>请求体：{@code {title, content, urgent}}；{@code urgent=true} 会向所有参赛者下发强制弹窗。</p>
     */
    @PostMapping("/announcements")
    public ApiResult<ContestAnnouncementVO> createAnnouncement(@PathVariable Long contestId,
                                                               @RequestBody Map<String, Object> body) {
        String title = body.get("title") == null ? null : String.valueOf(body.get("title"));
        String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
        boolean urgent = Boolean.parseBoolean(String.valueOf(body.getOrDefault("urgent", false)));
        return ApiResult.ok(service.createAnnouncement(contestId, title, content, urgent));
    }

    @DeleteMapping("/announcements/{annId}")
    public ApiResult<Void> deleteAnnouncement(@PathVariable Long contestId,
                                              @PathVariable Long annId) {
        service.deleteAnnouncement(contestId, annId);
        return ApiResult.ok(null);
    }

    // ---------------- 文件 ----------------

    @GetMapping("/files")
    public ApiResult<List<ContestFileVO>> listFiles(@PathVariable Long contestId) {
        return ApiResult.ok(service.listFiles(contestId));
    }

    @PostMapping("/files")
    public ApiResult<ContestFileVO> uploadFile(@PathVariable Long contestId,
                                               @RequestPart("file") MultipartFile file) throws IOException {
        return ApiResult.ok(service.uploadFile(contestId, file));
    }

    @DeleteMapping("/files/{fileId}")
    public ApiResult<Void> deleteFile(@PathVariable Long contestId,
                                      @PathVariable Long fileId) {
        service.deleteFile(contestId, fileId);
        return ApiResult.ok(null);
    }

    /** 下载比赛文件。 */
    @GetMapping("/files/{fileId}/download")
    public ResponseEntity<Resource> download(@PathVariable Long contestId,
                                             @PathVariable Long fileId) {
        ContestFile cf = service.loadFileForDownload(contestId, fileId);
        Path p = service.resolveFile(cf);
        Resource res = new FileSystemResource(p);
        String encoded = URLEncoder.encode(cf.getFilename(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        String type = cf.getContentType() == null
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                : cf.getContentType();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.parseMediaType(type))
                .body(res);
    }
}
