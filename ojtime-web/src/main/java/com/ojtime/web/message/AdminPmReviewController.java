package com.ojtime.web.message;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 私信内容复审（管理后台，阶段212）。
 *
 * <ul>
 *   <li>{@code GET  /api/admin/pm-reviews}  列表（status: pending / rejected / approved / aiApproved / all）</li>
 *   <li>{@code POST /api/admin/pm-reviews/{id}/approve} 通过（正常投递）</li>
 *   <li>{@code POST /api/admin/pm-reviews/{id}/reject}  驳回（收件人永远看不到）</li>
 * </ul>
 */
@RestController
public class AdminPmReviewController {

    private final PmAuditService service;

    public AdminPmReviewController(PmAuditService service) {
        this.service = service;
    }

    @GetMapping("/api/admin/pm-reviews")
    public Map<String, Object> list(@RequestParam(required = false) String status,
                                    @RequestParam(defaultValue = "1") long page,
                                    @RequestParam(defaultValue = "20") long size) {
        return service.list(status, page, size);
    }

    @PostMapping("/api/admin/pm-reviews/{id}/approve")
    public Map<String, Object> approve(@PathVariable Long id) {
        service.approve(id);
        return Map.of("ok", true);
    }

    @PostMapping("/api/admin/pm-reviews/{id}/reject")
    public Map<String, Object> reject(@PathVariable Long id, @RequestBody RejectRequest request) {
        service.reject(id, request.reason());
        return Map.of("ok", true);
    }
    public record RejectRequest(String reason) {}
}
