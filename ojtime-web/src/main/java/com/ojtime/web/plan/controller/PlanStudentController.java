package com.ojtime.web.plan.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.plan.dto.MyMapKpVO;
import com.ojtime.web.plan.dto.PlanTodayVO;
import com.ojtime.web.plan.service.PlanTaskService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 学习规划·学生端接口（方案 §3.2，B4）。
 *
 * <ul>
 *   <li>GET  /api/plan/today —— 今日任务组（无进行中组则服务端生成）</li>
 *   <li>POST /api/plan/items/{itemId}/give-up —— 放弃任务项（强校验提交记录）</li>
 *   <li>GET  /api/plan/my-map —— 我的知识点地图（四态 + 中文提示）</li>
 * </ul>
 * URL 闸门 PathPerms 对 /api/plan/** 要求 plan.use；service 内再精确 require，
 * 所有数据按当前登录学生 id 过滤，绝不返回他人数据。
 */
@RestController
@RequestMapping("/api/plan")
public class PlanStudentController {

    private final PlanTaskService planTaskService;

    public PlanStudentController(PlanTaskService planTaskService) {
        this.planTaskService = planTaskService;
    }

    /** 今日任务组：有进行中组直接返回，无则持咨询锁生成（并发安全）。 */
    @GetMapping("/today")
    public ApiResult<PlanTodayVO> today() {
        CurrentUser cu = requirePlanUse();
        return ApiResult.ok(planTaskService.today(cu.id()));
    }

    /** 放弃任务项：仅本人当前进行中组的 todo 项、且至少提交过一次可放弃。 */
    @PostMapping("/items/{itemId}/give-up")
    public ApiResult<PlanTodayVO> giveUp(@PathVariable Long itemId) {
        CurrentUser cu = requirePlanUse();
        return ApiResult.ok(planTaskService.giveUp(cu.id(), itemId));
    }

    /** 我的知识点地图：按 sort_order 返回全部知识点的本人状态与提示文案。 */
    @GetMapping("/my-map")
    public ApiResult<List<MyMapKpVO>> myMap() {
        CurrentUser cu = requirePlanUse();
        return ApiResult.ok(planTaskService.myMap(cu.id()));
    }

    private CurrentUser requirePlanUse() {
        CurrentUser cu = PermissionService.require(PermKeys.PLAN_USE, "需要学习规划使用权限（plan.use）");
        AuthUtils.requireUser();
        return cu;
    }
}
