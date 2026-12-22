package com.ojtime.web.discussion;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 回复审核队列（阶段211）。
 *
 * <p>内容命中审核后先隐藏，AI 复审通过则自动放出；无论结果如何都留在本队列，
 * 由管理员做最终确认。</p>
 *
 * <ul>
 *   <li>{@code GET  /api/admin/reply-reviews} —— 审核队列（默认只列待审）</li>
 *   <li>{@code POST /api/admin/reply-reviews/{id}/approve} —— 通过（对外显示）</li>
 *   <li>{@code POST /api/admin/reply-reviews/{id}/reject}  —— 驳回（保持隐藏）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/reply-reviews")
public class AdminReplyReviewController {

    private final ReplyReviewService reviewService;

    public AdminReplyReviewController(ReplyReviewService reviewService) {
        this.reviewService = reviewService;
    }

    /** 审核队列。status: pending（默认）/ rejected / approved / all。 */
    @GetMapping
    public ApiResult<Map<String, Object>> list(
            @RequestParam(defaultValue = "pending") String status,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(reviewService.list(status, page, size));
    }

    /** 通过：内容对外显示。 */
    @PostMapping("/{id}/approve")
    public ApiResult<Void> approve(@PathVariable Long id) {
        reviewService.approve(id);
        return ApiResult.ok(null);
    }

    /** 驳回：内容保持隐藏。 */
    @PostMapping("/{id}/reject")
    public ApiResult<Void> reject(@PathVariable Long id, @RequestBody RejectRequest request) {
        reviewService.reject(id, request.reason());
        return ApiResult.ok(null);
    }
    public record RejectRequest(String reason) {}
}
