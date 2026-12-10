package com.ojtime.web.record.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.record.dto.RejudgeLogPageVO;
import com.ojtime.web.record.service.RejudgeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 重测历史接口（管理员）。
 *
 * <p>挂在 {@code /api/admin/**} 下：SecurityConfig 已限制为教师/管理员；</p>
 * <p>service 层再校验管理员专属权限点 {@code judge.rejudge}，教师调用返回 403。</p>
 */
@RestController
@RequestMapping("/api/admin")
public class RejudgeLogController {

    private final RejudgeService rejudgeService;

    public RejudgeLogController(RejudgeService rejudgeService) {
        this.rejudgeService = rejudgeService;
    }

    /**
     * GET /api/admin/rejudge-logs?problemId=&page=&size= 重测历史（按时间倒序）。
     */
    @GetMapping("/rejudge-logs")
    public ApiResult<RejudgeLogPageVO> list(@RequestParam(required = false) Long problemId,
                                            @RequestParam(defaultValue = "1") long page,
                                            @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(rejudgeService.listLogs(problemId, page, size));
    }
}
