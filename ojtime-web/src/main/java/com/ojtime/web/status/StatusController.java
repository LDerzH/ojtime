package com.ojtime.web.status;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.status.dto.StatusVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站点实时状态（阶段28）。
 *
 * <p>{@code GET /api/status} 公开只读（SecurityConfig 已 permitAll），
 * 前端状态页每 5 秒轮询一次。</p>
 */
@RestController
@RequestMapping("/api/status")
public class StatusController {

    private final StatusService statusService;

    public StatusController(StatusService statusService) {
        this.statusService = statusService;
    }

    /** GET /api/status 实时状态快照。 */
    @GetMapping
    public ApiResult<StatusVO> status() {
        return ApiResult.ok(statusService.snapshot());
    }
}
