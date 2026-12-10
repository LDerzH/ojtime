package com.ojtime.web.admin;

import com.ojtime.web.admin.dto.BatchIdsRequest;
import com.ojtime.web.admin.dto.BatchMuteRequest;
import com.ojtime.web.admin.dto.BatchResultVO;
import com.ojtime.web.common.ApiResult;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 批量操作统一入口（阶段100「便于网站管理」）。
 *
 * <p>挂在 {@code /api/admin/**} 下；每个接口内部按对应权限点精确校验
 * （见 {@link AdminBatchService}）。返回统一 {@link BatchResultVO}（成功 / 失败 / 失败明细）。</p>
 */
@RestController
@RequestMapping("/api/admin/batch")
public class AdminBatchController {

    private final AdminBatchService adminBatchService;

    public AdminBatchController(AdminBatchService adminBatchService) {
        this.adminBatchService = adminBatchService;
    }

    /** POST /api/admin/batch/mute 批量禁言。需 mute.apply。 */
    @PostMapping("/mute")
    public ApiResult<BatchResultVO> mute(@RequestBody BatchMuteRequest req) {
        return ApiResult.ok(adminBatchService.batchMute(
                req == null ? null : req.getUids(),
                req == null ? null : req.getScope(),
                req == null ? null : req.getDurationSeconds(),
                req == null ? null : req.getReason()));
    }

    /** POST /api/admin/batch/unmute 批量解封。需 mute.lift。 */
    @PostMapping("/unmute")
    public ApiResult<BatchResultVO> unmute(@RequestBody BatchIdsRequest req) {
        return ApiResult.ok(adminBatchService.batchUnmute(pickUids(req)));
    }

    /** POST /api/admin/batch/pm/delete 批量删私信（软删）。需 pm.delete。 */
    @PostMapping("/pm/delete")
    public ApiResult<BatchResultVO> pmDelete(@RequestBody BatchIdsRequest req) {
        return ApiResult.ok(adminBatchService.batchPmDelete(pickIds(req)));
    }

    /** POST /api/admin/batch/problem/delete 批量删题（软删）。需 problem.delete 或 problem.edit.any。 */
    @PostMapping("/problem/delete")
    public ApiResult<BatchResultVO> problemDelete(@RequestBody BatchIdsRequest req) {
        return ApiResult.ok(adminBatchService.batchProblemDelete(pickIds(req)));
    }

    /** GET /api/admin/batch/export/users 导出用户 Excel。需 user.view。 */
    @GetMapping("/export/users")
    public void exportUsers(HttpServletResponse response) throws IOException {
        prepareDownload(response, "用户导出.xlsx");
        adminBatchService.exportUsers(response.getOutputStream());
    }

    /** GET /api/admin/batch/export/records 导出提交记录 Excel。需 record.view.staff。 */
    @GetMapping("/export/records")
    public void exportRecords(HttpServletResponse response) throws IOException {
        prepareDownload(response, "提交记录导出.xlsx");
        adminBatchService.exportRecords(response.getOutputStream());
    }

    // ------------------------------------------------------------------

    private static java.util.List<Long> pickUids(BatchIdsRequest req) {
        if (req == null) {
            return java.util.List.of();
        }
        return req.getUids() != null ? req.getUids() : req.getIds();
    }

    private static java.util.List<Long> pickIds(BatchIdsRequest req) {
        if (req == null) {
            return java.util.List.of();
        }
        return req.getIds() != null ? req.getIds() : req.getUids();
    }

    private static void prepareDownload(HttpServletResponse response, String filename) {
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
    }
}
