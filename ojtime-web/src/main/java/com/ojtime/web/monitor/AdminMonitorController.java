package com.ojtime.web.monitor;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.monitor.dto.MonitorSnapshotVO;
import com.ojtime.web.monitor.dto.OnlineUserVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 运行监控接口（阶段100「便于网站管理」）。
 *
 * <p>只读接口，需管理员专属权限点 {@code system.monitor}（由 {@link MonitorService} 校验）。
 * 纯查询，不埋审计。</p>
 */
@RestController
@RequestMapping("/api/admin/monitor")
public class AdminMonitorController {

    private final MonitorService monitorService;

    public AdminMonitorController(MonitorService monitorService) {
        this.monitorService = monitorService;
    }

    /** GET /api/admin/monitor/snapshot 运行快照（JVM / CPU / 内存 / 磁盘 / 连接池 / 在线）。需 system.monitor。 */
    @GetMapping("/snapshot")
    public ApiResult<MonitorSnapshotVO> snapshot() {
        return ApiResult.ok(monitorService.snapshot());
    }

    /**
     * GET /api/admin/monitor/online-users 在线用户名单（最近活跃，按时间降序）。
     * 需 system.monitor。返回含真名（仅管理员可见）。
     */
    @GetMapping("/online-users")
    public ApiResult<List<OnlineUserVO>> onlineUsers() {
        return ApiResult.ok(monitorService.onlineUsers());
    }
}
