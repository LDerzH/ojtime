package com.ojtime.web.report;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.report.dto.ReportHandleRequest;
import com.ojtime.web.report.dto.ReportVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 举报管理接口（阶段26）。
 *
 * <p>挂在 {@code /api/admin/reports} 下；SecurityConfig 限教师/管理员，
 * 具体操作再在 {@link ReportService} 内校验权限点 {@code content.moderate}（teacher 起）。</p>
 */
@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportController {

    private final ReportService reportService;

    public AdminReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /** GET /api/admin/reports?status=&userId= 举报列表（含目标摘要）；userId 可选=按被举报对象作者过滤。 */
    @GetMapping
    public ApiResult<List<ReportVO>> list(@RequestParam(required = false) String status,
                                          @RequestParam(required = false) Long userId) {
        return ApiResult.ok(reportService.adminList(status, userId));
    }

    @GetMapping("/{id}/content")
    public ApiResult<ReportService.TargetContent> content(@PathVariable Long id) {
        return ApiResult.ok(reportService.targetContent(id));
    }

    /** POST /api/admin/reports/{id}/handle 处理举报（delete / ignore）。 */
    @PostMapping("/{id}/handle")
    public ApiResult<ReportVO> handle(@PathVariable Long id,
                                      @RequestBody ReportHandleRequest req) {
        return ApiResult.ok(reportService.handle(id, req));
    }
}
