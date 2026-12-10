package com.ojtime.web.announcement;

import com.ojtime.web.announcement.dto.AnnouncementPageVO;
import com.ojtime.web.announcement.dto.AnnouncementVO;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.version.dto.ContentVersionVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 公告公开接口（阶段12）。
 *
 * <p>{@code GET /api/announcements} 与 {@code GET /api/announcements/{id}}
 * 公开可读（SecurityConfig 已 permitAll）；只返回已发布公告。</p>
 */
@RestController
@RequestMapping("/api/announcements")
public class AnnouncementController {

    private final AnnouncementService announcementService;

    public AnnouncementController(AnnouncementService announcementService) {
        this.announcementService = announcementService;
    }

    /** GET /api/announcements 公开分页列表（已发布，pin DESC、created_at DESC）。 */
    @GetMapping
    public ApiResult<AnnouncementPageVO> list(@RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(announcementService.list(page, size));
    }

    /** GET /api/announcements/{id} 公开详情（浏览量 +1）。 */
    @GetMapping("/{id}")
    public ApiResult<AnnouncementVO> get(@PathVariable Long id) {
        return ApiResult.ok(announcementService.get(id));
    }

    /**
     * GET /api/announcements/popup-pending 当前用户待弹窗的最新一条公告（需登录）。
     * 无则返回 data=null。
     */
    @GetMapping("/popup-pending")
    public ApiResult<AnnouncementVO> popupPending() {
        return ApiResult.ok(announcementService.popupPending());
    }

    /**
     * POST /api/announcements/{id}/popup-read 标记该公告弹窗已读（需登录，幂等）。
     */
    @PostMapping("/{id}/popup-read")
    public ApiResult<Void> markPopupRead(@PathVariable Long id) {
        announcementService.markPopupRead(id);
        return ApiResult.ok(null);
    }

    /** GET /api/announcements/{id}/versions 历史版本列表（作者本人或公告管理员）。 */
    @GetMapping("/{id}/versions")
    public ApiResult<List<ContentVersionVO>> versions(@PathVariable Long id) {
        return ApiResult.ok(announcementService.versions(id));
    }

    /** GET /api/announcements/{id}/versions/{versionNo} 某历史版本正文（作者本人或公告管理员）。 */
    @GetMapping("/{id}/versions/{versionNo}")
    public ApiResult<ContentVersionVO> version(@PathVariable Long id, @PathVariable int versionNo) {
        return ApiResult.ok(announcementService.version(id, versionNo));
    }

    /** POST /api/announcements/{id}/versions/{versionNo}/rollback 回滚（公告管理员）。 */
    @PostMapping("/{id}/versions/{versionNo}/rollback")
    public ApiResult<AnnouncementVO> rollback(@PathVariable Long id, @PathVariable int versionNo) {
        return ApiResult.ok(announcementService.rollback(id, versionNo));
    }
}
