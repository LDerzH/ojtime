package com.ojtime.web.contest;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.*;

/**
 * 比赛防切屏全屏监控接口。
 */
@RestController
@RequestMapping("/api/contests/{id}/screen-switch")
public class ContestScreenSwitchController {
    private final ContestScreenSwitchService service;

    public ContestScreenSwitchController(ContestScreenSwitchService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResult<ContestScreenSwitchService.ReportResult> report(
            @PathVariable Long id,
            @RequestBody(required = false) ContestScreenSwitchService.ReportRequest req) {
        return ApiResult.ok(service.report(id, req));
    }

    @GetMapping("/my")
    public ApiResult<ContestScreenSwitchService.MyStatus> myStatus(@PathVariable Long id) {
        return ApiResult.ok(service.myStatus(id));
    }

    @PostMapping("/heartbeat")
    public ApiResult<java.util.Map<String, Object>> heartbeat(
            @PathVariable Long id,
            @RequestBody(required = false) java.util.Map<String, String> body) {
        String pid = body == null ? null : body.get("problemPid");
        service.recordHeartbeat(id, pid);
        return ApiResult.ok(java.util.Map.of("ok", true, "serverTime", java.time.OffsetDateTime.now()));
    }

    @GetMapping
    public ApiResult<ContestScreenSwitchService.Overview> overview(
            @PathVariable Long id,
            @RequestParam(required = false) Long userId) {
        return ApiResult.ok(service.reportOverview(id, userId));
    }
}
