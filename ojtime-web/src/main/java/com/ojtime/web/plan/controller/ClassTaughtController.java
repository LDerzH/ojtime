package com.ojtime.web.plan.controller;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.plan.dto.TaughtKpRow;
import com.ojtime.web.plan.dto.TaughtMarkVO;
import com.ojtime.web.plan.dto.TaughtUpsertRequest;
import com.ojtime.web.plan.service.ClassTaughtService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 上课勾选（方案 §3.3 ⑦）。
 *
 * <p>URL 层在 SecurityConfig 总闸门前显式放行：POST 需 plan.teach.manage，
 * GET 需 plan.teach.manage 或 plan.board.view；service 内再精确 require。</p>
 */
@RestController
public class ClassTaughtController {

    private final ClassTaughtService taughtService;

    public ClassTaughtController(ClassTaughtService taughtService) {
        this.taughtService = taughtService;
    }

    /** POST /api/admin/classes/{classId}/taught —— 勾选本次课讲授知识点（含下游开放）。 */
    @PostMapping("/api/admin/classes/{classId}/taught")
    public ApiResult<TaughtMarkVO> markTaught(@PathVariable Long classId,
                                              @RequestBody TaughtUpsertRequest req) {
        CurrentUser cu = PermissionService.require(
                com.ojtime.web.auth.perm.PermKeys.PLAN_TEACH_MANAGE);
        return ApiResult.ok(taughtService.markTaught(classId, req, cu));
    }

    /** GET /api/admin/classes/{classId}/taught —— 某班已讲授知识点清单（含讲授时间）。 */
    @GetMapping("/api/admin/classes/{classId}/taught")
    public ApiResult<List<TaughtKpRow>> listTaught(@PathVariable Long classId) {
        return ApiResult.ok(taughtService.listTaught(classId));
    }
}
