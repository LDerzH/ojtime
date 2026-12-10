package com.ojtime.web.plan.controller;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.plan.setting.PlanSettings;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 学习规划·教练端骨架（B1 地基）。
 *
 * <p>本批只有权限探针 + 参数快照，验证五枚管理权限点的 401/403/200 矩阵与
 * plan.* 配置的热生效；正式接口（知识点 CRUD、标签导入、题目标注、上课勾选、
 * 看板、改状态）自 B2 起按方案 §3.3 落地，届时删除探针。</p>
 *
 * <p>路径都在 {@code /api/admin/**} 总闸门之后：纯学生 URL 层即 403；
 * 穿过后由这里的 {@link PermissionService#require} 精确判定具体权限点。</p>
 */
@RestController
public class PlanAdminSkeletonController {

    private final PlanSettings planSettings;

    public PlanAdminSkeletonController(PlanSettings planSettings) {
        this.planSettings = planSettings;
    }

    /** 知识点维护探针（B2 正式路径同为 /api/admin/kps；看板 view 也允许读）。 */
    @GetMapping("/api/admin/kps/ping")
    public ApiResult<Map<String, Object>> kpPing() {
        CurrentUser cu = PermissionService.requireAny(
                PermKeys.PLAN_KP_MANAGE, PermKeys.PLAN_BOARD_VIEW);
        return ApiResult.ok(Map.of("userId", cu.id(), "path", "/api/admin/kps"));
    }

    /** 题目标注探针（B2：/api/admin/problems/kp/**）。 */
    @GetMapping("/api/admin/plan/ping/label")
    public ApiResult<Map<String, Object>> labelPing() {
        CurrentUser cu = PermissionService.require(PermKeys.PLAN_LABEL_MANAGE);
        return ApiResult.ok(Map.of("userId", cu.id(), "perm", PermKeys.PLAN_LABEL_MANAGE));
    }

    /** 上课勾选探针（B3：/api/admin/classes/{classId}/taught）。 */
    @GetMapping("/api/admin/plan/ping/teach")
    public ApiResult<Map<String, Object>> teachPing() {
        CurrentUser cu = PermissionService.require(PermKeys.PLAN_TEACH_MANAGE);
        return ApiResult.ok(Map.of("userId", cu.id(), "perm", PermKeys.PLAN_TEACH_MANAGE));
    }

    /** 看板/掌握表探针（B3/B6：/api/admin/classes/{classId}/board）。 */
    @GetMapping("/api/admin/plan/ping/board")
    public ApiResult<Map<String, Object>> boardPing() {
        CurrentUser cu = PermissionService.require(PermKeys.PLAN_BOARD_VIEW);
        return ApiResult.ok(Map.of("userId", cu.id(), "perm", PermKeys.PLAN_BOARD_VIEW));
    }

    /** 手动改状态/批量设起点探针（B3；管理员专属，fcm 不授此点）。 */
    @GetMapping("/api/admin/plan/ping/state")
    public ApiResult<Map<String, Object>> statePing() {
        CurrentUser cu = PermissionService.require(PermKeys.PLAN_STATE_MANAGE);
        return ApiResult.ok(Map.of("userId", cu.id(), "perm", PermKeys.PLAN_STATE_MANAGE));
    }

    /** 学习规划全部参数当前生效值（仅系统设置管理员；供热生效验证，B6 并入站点设置分组）。 */
    @GetMapping("/api/admin/plan/settings")
    public ApiResult<Map<String, String>> settings() {
        PermissionService.require(PermKeys.SYSTEM_SETTING);
        return ApiResult.ok(planSettings.snapshot());
    }
}
