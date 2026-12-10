package com.ojtime.web.announcement;

import com.ojtime.web.announcement.dto.AnnouncementCreateRequest;
import com.ojtime.web.announcement.dto.AnnouncementPageVO;
import com.ojtime.web.announcement.dto.AnnouncementUpdateRequest;
import com.ojtime.web.announcement.dto.AnnouncementVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公告管理接口（阶段12）。
 *
 * <p>路径挂在 {@code /api/admin/announcements} 下，SecurityConfig 保证教师/管理员可进入；
 * 具体写操作再在 {@link AnnouncementService} 内校验教师及以上（permission &gt;= 10）。</p>
 */
@RestController
@RequestMapping("/api/admin/announcements")
public class AdminAnnouncementController {

    private final AnnouncementService announcementService;

    public AdminAnnouncementController(AnnouncementService announcementService) {
        this.announcementService = announcementService;
    }

    /** GET /api/admin/announcements 全量列表（含未发布，pin DESC、created_at DESC）。 */
    @GetMapping
    public ApiResult<AnnouncementPageVO> list(@RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(announcementService.adminList(page, size));
    }

    /** POST /api/admin/announcements 创建公告（教师/管理员）。 */
    @PostMapping
    public ApiResult<AnnouncementVO> create(@RequestBody AnnouncementCreateRequest req) {
        return ApiResult.ok(announcementService.create(req));
    }

    /** PUT /api/admin/announcements/{id} 更新公告（教师/管理员）。 */
    @PutMapping("/{id}")
    public ApiResult<AnnouncementVO> update(@PathVariable Long id,
                                            @RequestBody AnnouncementUpdateRequest req) {
        return ApiResult.ok(announcementService.update(id, req));
    }

    /** DELETE /api/admin/announcements/{id} 删除公告（教师/管理员）。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        announcementService.delete(id);
        return ApiResult.ok(null);
    }
}
