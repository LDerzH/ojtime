package com.ojtime.web.teachplan;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.teachplan.dto.ClazzTeachPlanProgressVO;
import com.ojtime.web.teachplan.dto.ClazzTeachPlanVO;
import com.ojtime.web.teachplan.dto.StageAdvanceRequest;
import com.ojtime.web.teachplan.dto.StageAdvanceResultVO;
import com.ojtime.web.teachplan.dto.TeachPlanBindRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 班级挂载教学计划接口（155 Slice1）+ 阶段达标推进（156 Slice2）。
 *
 * <p>路径前缀：{@code /api/clazz/{clazzId}/teach-plan}。
 * 权限：{@code train.manage} + 班级创建者/管理员（校验在 service 层）。</p>
 */
@RestController
@RequestMapping("/api/clazz/{clazzId}/teach-plan")
public class ClazzTeachPlanController {

    private final TeachPlanService service;
    private final TeachStageProgressService stageService;

    public ClazzTeachPlanController(TeachPlanService service,
                                    TeachStageProgressService stageService) {
        this.service = service;
        this.stageService = stageService;
    }

    /** GET 该班当前挂的计划 + 当前阶段 + 各阶段状态。 */
    @GetMapping
    public ApiResult<ClazzTeachPlanVO> get(@PathVariable Long clazzId) {
        return ApiResult.ok(service.clazzPlan(clazzId));
    }

    /** PUT 挂载/切换教学计划（body: {teachPlanId}）。 */
    @PutMapping
    public ApiResult<ClazzTeachPlanVO> bind(@PathVariable Long clazzId,
                                            @RequestBody TeachPlanBindRequest req) {
        return ApiResult.ok(service.bindClazz(clazzId, req));
    }

    /** DELETE 解绑。 */
    @DeleteMapping
    public ApiResult<Void> unbind(@PathVariable Long clazzId) {
        service.unbindClazz(clazzId);
        return ApiResult.ok(null);
    }

    /** GET 阶段进度总览（156 Slice2）：逐阶段状态 + 达标判定（汇总 + 逐学生）。 */
    @GetMapping("/progress")
    public ApiResult<ClazzTeachPlanProgressVO> progress(@PathVariable Long clazzId) {
        return ApiResult.ok(stageService.clazzProgress(clazzId));
    }

    /** POST 老师确认推进到下一阶段（156 Slice2）。body 可带 {generateNext:true}。 */
    @PostMapping("/stages/{seq}/advance")
    public ApiResult<StageAdvanceResultVO> advance(@PathVariable Long clazzId,
                                                   @PathVariable Integer seq,
                                                   @RequestBody(required = false) StageAdvanceRequest req) {
        return ApiResult.ok(stageService.advance(clazzId, seq, req));
    }

    /** POST 生成下一阶段训练（156 Slice2）：生成第 seq+1 阶段（seq=0 → 第 1 阶段）。 */
    @PostMapping("/stages/{seq}/generate-next")
    public ApiResult<StageAdvanceResultVO> generateNext(@PathVariable Long clazzId,
                                                        @PathVariable Integer seq,
                                                        @RequestBody(required = false) StageAdvanceRequest req) {
        return ApiResult.ok(stageService.generateNext(clazzId, seq, req));
    }
}
