package com.ojtime.web.record.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.dto.RecordJudgeHistoryVO;
import com.ojtime.web.record.dto.RecordPageVO;
import com.ojtime.web.record.dto.SubmitRequest;
import com.ojtime.web.record.service.RecordService;
import com.ojtime.web.record.service.RejudgeService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 提交记录接口。
 */
@RestController
@RequestMapping("/api/records")
public class RecordController {

    private final RecordService recordService;
    private final RejudgeService rejudgeService;

    public RecordController(RecordService recordService, RejudgeService rejudgeService) {
        this.recordService = recordService;
        this.rejudgeService = rejudgeService;
    }

    /**
     * POST /api/records 提交代码，创建 WAITING 记录。
     */
    @PostMapping
    public ApiResult<RecordDetailVO> submit(@RequestBody SubmitRequest req) {
        return ApiResult.ok(recordService.submit(req));
    }

    /**
     * GET /api/records 分页提交列表（「我的提交」）。
     *
     * <p>学生仅看自己；教师/管理员看全部。支持 status / problemId 筛选。</p>
     */
    @GetMapping
    public ApiResult<RecordPageVO> list(@RequestParam(defaultValue = "1") long page,
                                        @RequestParam(defaultValue = "20") long size,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) Long problemId,
                                        @RequestParam(required = false) String language,
                                        @RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                        @RequestParam(required = false) Long userId,
                                        @RequestParam(required = false) Long contestId,
                                        @RequestParam(required = false) Long clazzId) {
        return ApiResult.ok(recordService.list(page, size, status, problemId,
                language, keyword, from, to, userId, contestId, clazzId));
    }

    /**
     * GET /api/records/{id} 查询提交结果（总状态 + 逐点明细）。
     */
    @GetMapping("/{id}")
    public ApiResult<RecordDetailVO> getRecord(@PathVariable Long id) {
        return ApiResult.ok(recordService.getRecord(id));
    }

    /**
     * POST /api/records/{id}/rejudge 重测（仅管理员 judge.rejudge）。
     *
     * <p>重置为 WAITING 并清空旧明细，调度器会自动重新判题。</p>
     */
    @PostMapping("/{id}/rejudge")
    public ApiResult<RecordDetailVO> rejudge(@PathVariable Long id) {
        return ApiResult.ok(recordService.rejudge(id));
    }

    /** POST /api/records/{id}/cancel：取消成绩（作废某条提交，不计入榜单）。 */
    @PostMapping("/{id}/cancel")
    public ApiResult<RecordDetailVO> cancel(@PathVariable Long id) {
        return ApiResult.ok(recordService.cancelScore(id, true));
    }

    /** POST /api/records/{id}/uncancel：恢复成绩（撤销取消）。 */
    @PostMapping("/{id}/uncancel")
    public ApiResult<RecordDetailVO> uncancel(@PathVariable Long id) {
        return ApiResult.ok(recordService.cancelScore(id, false));
    }

    /**
     * GET /api/records/{id}/judge-history 历次评测存档（阶段161）。
     *
     * <p>权限：提交者本人 或 管理员（judge.rejudge），其余 403，记录不存在 404。</p>
     */
    @GetMapping("/{id}/judge-history")
    public ApiResult<List<RecordJudgeHistoryVO>> judgeHistory(@PathVariable Long id) {
        return ApiResult.ok(rejudgeService.listJudgeHistory(id));
    }
}
