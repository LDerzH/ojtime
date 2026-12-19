package com.ojtime.web.dashboard;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {
    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    public ResponseEntity<ApiResult<DashboardService.Overview>> overview() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResult.ok(service.overview(AuthUtils.requireUser())));
    }
}
