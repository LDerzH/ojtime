package com.ojtime.web.avatar;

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
 * 头像审核（阶段207，被动审核）。
 *
 * <p>口径：用户上传头像后<b>立即生效并公开展示</b>，不做前置拦截；
 * 管理员事后主动检查，发现不合格的调用下架接口，前端随即不再显示（回退默认头像）。</p>
 *
 * <p>接口：</p>
 * <ul>
 *   <li>{@code GET  /api/admin/avatars} —— 头像列表（分页，可按状态筛选）</li>
 *   <li>{@code POST /api/admin/avatars/{userId}/reject}  —— 下架某用户头像</li>
 *   <li>{@code POST /api/admin/avatars/{userId}/restore} —— 恢复显示（撤销误判）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/avatars")
public class AdminAvatarController {

    private final AvatarAuditService avatarAuditService;

    public AdminAvatarController(AvatarAuditService avatarAuditService) {
        this.avatarAuditService = avatarAuditService;
    }

    /**
     * 头像列表。
     *
     * @param status {@code all}（默认）/ {@code visible}（正常显示）/ {@code rejected}（已下架）
     * @param keyword 用户名或真名模糊搜索，可空
     */
    @GetMapping
    public ApiResult<Map<String, Object>> list(
            @RequestParam(defaultValue = "all") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "30") int size,
            @RequestParam(required = false) String keyword) {
        return ApiResult.ok(avatarAuditService.list(status, page, size, keyword));
    }

    /** 下架头像（记录原因与时间）。 */
    @PostMapping("/{userId}/reject")
    public ApiResult<Void> reject(@PathVariable Long userId,
                                  @RequestBody(required = false) RejectRequest req) {
        avatarAuditService.reject(userId, req == null ? null : req.reason());
        return ApiResult.ok(null);
    }

    /** 恢复显示（清除下架标记）。 */
    @PostMapping("/{userId}/restore")
    public ApiResult<Void> restore(@PathVariable Long userId) {
        avatarAuditService.restore(userId);
        return ApiResult.ok(null);
    }

    /** 下架请求体。 */
    public record RejectRequest(String reason) {
    }
}
