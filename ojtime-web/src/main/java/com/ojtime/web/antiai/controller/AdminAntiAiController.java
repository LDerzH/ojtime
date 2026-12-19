package com.ojtime.web.antiai.controller;

import com.ojtime.web.antiai.dto.AntiAiViolationPageVO;
import com.ojtime.web.antiai.dto.AntiAiViolationVO;
import com.ojtime.web.antiai.dto.MarkCheaterRequest;
import com.ojtime.web.antiai.dto.RevokeViolationRequest;
import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.*;

/**
 * 管理后台：AI 作弊记录管理。
 */
@RestController
@RequestMapping("/api/admin/anti-ai")
public class AdminAntiAiController {

    private final AntiAiService antiAiService;

    public AdminAntiAiController(AntiAiService antiAiService) {
        this.antiAiService = antiAiService;
    }

    /**
     * 分页查询 AI 作弊违规记录。
     *
     * @param page      页码（从 1 开始）
     * @param size      每页大小
     * @param userId    按用户筛选（可选）
     * @param problemId 按题目筛选（可选）
     * @param status    状态：all / active / expired / revoked（默认 all）
     * @param source    来源：all / auto / manual（默认 all）
     */
    @GetMapping("/violations")
    public ApiResult<AntiAiViolationPageVO> listViolations(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) Long problemId,
            @RequestParam(defaultValue = "all") String status,
            @RequestParam(defaultValue = "all") String source) {
        return ApiResult.ok(antiAiService.listViolations(page, size, userId, problemId, status, source));
    }

    /**
     * 获取单条违规记录详情。
     */
    @GetMapping("/violations/{id}")
    public ApiResult<AntiAiViolationVO> getViolation(@PathVariable Long id) {
        return ApiResult.ok(antiAiService.getViolationDetail(id));
    }

    /**
     * 撤销单条作弊处罚。
     */
    @PostMapping("/violations/{id}/revoke")
    public ApiResult<Void> revokeViolation(@PathVariable Long id,
                                            @RequestBody(required = false) RevokeViolationRequest req) {
        Long adminId = AuthUtils.requireUser().id();
        String reason = (req != null) ? req.getReason() : null;
        antiAiService.revokeViolation(id, adminId, reason);
        return ApiResult.ok(null);
    }

    /**
     * 恢复单条已撤销的作弊处罚（撤销的逆操作）。
     */
    @PostMapping("/violations/{id}/restore")
    public ApiResult<Void> restoreViolation(@PathVariable Long id) {
        Long adminId = AuthUtils.requireUser().id();
        antiAiService.restoreViolation(id, adminId);
        return ApiResult.ok(null);
    }

    /**
     * 手动标记某用户为作弊者。
     */
    @PostMapping("/users/{userId}/mark")
    public ApiResult<Void> markCheater(@PathVariable Long userId,
                                        @RequestBody(required = false) MarkCheaterRequest req) {
        Long adminId = AuthUtils.requireUser().id();
        String reason = (req != null) ? req.getReason() : null;
        antiAiService.markCheater(userId, adminId, reason);
        return ApiResult.ok(null);
    }

    /**
     * 解除用户的作弊者标记（撤销所有违规处罚）。
     */
    @PostMapping("/users/{userId}/unmark")
    public ApiResult<Void> unmarkCheater(@PathVariable Long userId) {
        Long adminId = AuthUtils.requireUser().id();
        antiAiService.unmarkCheater(userId, adminId);
        return ApiResult.ok(null);
    }
}
