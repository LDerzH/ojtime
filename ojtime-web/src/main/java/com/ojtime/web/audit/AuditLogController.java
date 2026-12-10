package com.ojtime.web.audit;

import com.ojtime.web.audit.dto.AuditActionVO;
import com.ojtime.web.audit.dto.AuditLogPageVO;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 审计日志接口（阶段57）。
 *
 * <p>挂在 {@code /api/admin/**} 下：SecurityConfig 已限制为「已登录 + 任意管理类权限点」；
 * 本控制器再校验管理员专属权限点 {@link PermKeys#SYSTEM_AUDIT}，非管理员返回 403。</p>
 */
@RestController
@RequestMapping("/api/admin")
public class AuditLogController {

    private final AuditService auditService;

    public AuditLogController(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * GET /api/admin/audit-logs 分页查询审计日志（时间倒序）。
     *
     * <p>筛选：{@code actorId} / {@code action} / {@code targetType} / {@code from} / {@code to}
     * / {@code keyword}（模糊命中 目标名 / 目标 id / 操作人 / 动作）。</p>
     *
     * @param from 起始时间（含，ISO-8601，如 {@code 2026-01-01T00:00:00Z}）
     * @param to   结束时间（含，ISO-8601）
     */
    @GetMapping("/audit-logs")
    public ApiResult<AuditLogPageVO> list(@RequestParam(required = false) Long actorId,
                                          @RequestParam(required = false) String action,
                                          @RequestParam(required = false) String targetType,
                                          @RequestParam(required = false) String from,
                                          @RequestParam(required = false) String to,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(defaultValue = "1") long page,
                                          @RequestParam(defaultValue = "20") long size) {
        PermissionService.require(PermKeys.SYSTEM_AUDIT, "无权限查看审计日志");
        return ApiResult.ok(auditService.list(actorId, action, targetType,
                parseTime(from), parseTime(to), keyword, page, size));
    }

    /**
     * GET /api/admin/audit-logs/actions 可选动作清单（供前端筛选下拉）。
     */
    @GetMapping("/audit-logs/actions")
    public ApiResult<List<AuditActionVO>> actions() {
        PermissionService.require(PermKeys.SYSTEM_AUDIT, "无权限查看审计日志");
        return ApiResult.ok(auditService.availableActions());
    }

    /** 解析时间参数：空 → null；支持带时区的 ISO-8601，或本地日期时间（按服务器时区）。 */
    private static OffsetDateTime parseTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        try {
            return OffsetDateTime.parse(v);
        } catch (Exception ignored) {
            // 退化到「本地日期时间」
        }
        try {
            return LocalDateTime.parse(v).atZone(ZoneId.systemDefault()).toOffsetDateTime();
        } catch (Exception e) {
            throw new IllegalArgumentException("时间格式非法（应为 ISO-8601）: " + raw);
        }
    }
}
