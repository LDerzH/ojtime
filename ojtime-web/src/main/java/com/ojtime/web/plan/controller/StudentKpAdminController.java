package com.ojtime.web.plan.controller;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.plan.dto.RetestFailRequest;
import com.ojtime.web.plan.dto.StudentKpDetailVO;
import com.ojtime.web.plan.dto.StudentKpStateBatchRequest;
import com.ojtime.web.plan.dto.StudentKpStateVO;
import com.ojtime.web.plan.service.StudentKpStateService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 学生掌握状态教练端接口（方案 §3.3 ⑨⑩）。
 *
 * <ul>
 *   <li>PUT /api/admin/students/kp-state：批量设起点 / 手动改状态（plan.state.manage）；</li>
 *   <li>POST /api/admin/students/kp-state/retest-fail：手动登记复测失败（同点；B5 回调走服务内核）；</li>
 *   <li>GET /api/admin/students/{sid}/kps[/{kpId}]：单生状态列表 / 单点详情（plan.board.view）。</li>
 * </ul>
 */
@RestController
public class StudentKpAdminController {

    private final StudentKpStateService stateService;

    public StudentKpAdminController(StudentKpStateService stateService) {
        this.stateService = stateService;
    }

    /** 批量改状态（多学生 × 多知识点），事后逐学生跑下游开放检查。 */
    @PutMapping("/api/admin/students/kp-state")
    public ApiResult<Map<String, Object>> batchSetState(@RequestBody StudentKpStateBatchRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.PLAN_STATE_MANAGE);
        return ApiResult.ok(stateService.batchSetState(req, cu));
    }

    /** 手动登记复测失败（retest → learning，计数清零、failStreak 不变）。 */
    @PostMapping("/api/admin/students/kp-state/retest-fail")
    public ApiResult<Map<String, Object>> retestFail(@RequestBody RetestFailRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.PLAN_STATE_MANAGE);
        return ApiResult.ok(stateService.retestFail(req, cu));
    }

    /** 单生全部状态行（无行的未学格子不返回，由前端按全量 kp 补）。 */
    @GetMapping("/api/admin/students/{sid}/kps")
    public ApiResult<List<StudentKpStateVO>> listStates(@PathVariable Long sid) {
        return ApiResult.ok(stateService.listStates(sid));
    }

    /** 单生单点详情：状态（无行合成未学）+ 日志分页 + 计数。 */
    @GetMapping("/api/admin/students/{sid}/kps/{kpId}")
    public ApiResult<StudentKpDetailVO> detail(@PathVariable Long sid,
                                               @PathVariable Long kpId,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return ApiResult.ok(stateService.detail(sid, kpId, page, size));
    }
}
