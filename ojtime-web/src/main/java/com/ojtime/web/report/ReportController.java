package com.ojtime.web.report;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.report.dto.ReportCreateRequest;
import com.ojtime.web.report.dto.ReportVO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 举报接口（阶段26）。
 *
 * <p>{@code POST /api/reports} 需登录（不在白名单，SecurityConfig 要求 authenticated）；
 * 任何登录用户均可举报，同一目标同一人重复举报幂等。</p>
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /** POST /api/reports 举报讨论/回复（登录即可）。 */
    @PostMapping
    public ApiResult<ReportVO> create(@RequestBody ReportCreateRequest req) {
        return ApiResult.ok(reportService.create(req));
    }
}
