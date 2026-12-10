package com.ojtime.web.audit;

import com.ojtime.web.audit.dto.AuditAlertPageVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审计告警接口（阶段100「便于网站管理」· 审计告警）。
 *
 * <p>挂在 {@code /api/admin/**} 下；内部校验管理员专属权限点 {@code system.audit}
 * （由 {@link AuditAlertService} 统一负责）。</p>
 */
@RestController
@RequestMapping("/api/admin/audit-alerts")
public class AdminAuditAlertController {

    private final AuditAlertService auditAlertService;

    public AdminAuditAlertController(AuditAlertService auditAlertService) {
        this.auditAlertService = auditAlertService;
    }

    /** GET /api/admin/audit-alerts/list 分页列出告警。需 system.audit。 */
    @GetMapping("/list")
    public ApiResult<AuditAlertPageVO> list(@RequestParam(required = false) Boolean acknowledged,
                                            @RequestParam(defaultValue = "1") long page,
                                            @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(auditAlertService.list(page, size, acknowledged));
    }

    /** POST /api/admin/audit-alerts/{id}/ack 标记已处理。需 system.audit。 */
    @PostMapping("/{id}/ack")
    public ApiResult<Void> ack(@PathVariable Long id) {
        auditAlertService.ack(id);
        return ApiResult.ok(null);
    }
}
