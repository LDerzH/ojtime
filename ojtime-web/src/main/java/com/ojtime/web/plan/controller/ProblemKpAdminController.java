package com.ojtime.web.plan.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.plan.dto.DifficultyConvertRequest;
import com.ojtime.web.plan.dto.DifficultyConvertVO;
import com.ojtime.web.plan.dto.ProblemKpBatchRequest;
import com.ojtime.web.plan.dto.ProblemKpUpsertRequest;
import com.ojtime.web.plan.dto.ProblemKpVO;
import com.ojtime.web.plan.service.ProblemKpService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 学习规划 · 教练端题目标注（B2）。
 *
 * <p>路径全部在 {@code /api/admin/problems} 下，URL 层由 SecurityConfig 对
 * {@code /api/admin/problems/kp}、{@code /api/admin/problems/*&#47;kp} 显式放行
 * （plan.* 不在员工集内，必须前置放行，否则自定义角色会被总闸门拦死）；
 * 具体权限点由 service 层 require（写入 = plan.label.manage）。</p>
 */
@RestController
@RequestMapping("/api/admin/problems")
public class ProblemKpAdminController {

    private final ProblemKpService service;

    public ProblemKpAdminController(ProblemKpService service) {
        this.service = service;
    }

    /**
     * GET /api/admin/problems/kp —— 标注列表。
     *
     * @param kpId      按知识点过滤
     * @param level     basic / adv
     * @param keyword   题号或标题模糊
     * @param unlabeled true 时只看未标注题
     */
    @GetMapping("/kp")
    public ApiResult<Map<String, Object>> list(@RequestParam(required = false) Long kpId,
                                               @RequestParam(required = false) String level,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) Boolean unlabeled,
                                               @RequestParam(defaultValue = "1") Integer page,
                                               @RequestParam(defaultValue = "20") Integer size) {
        return ApiResult.ok(service.list(kpId, level, keyword, unlabeled, page, size));
    }

    /** PUT /api/admin/problems/kp/batch —— 批量标注（单事务，全成功才提交）。 */
    @PutMapping("/kp/batch")
    public ApiResult<Map<String, Object>> batch(@RequestBody ProblemKpBatchRequest req) {
        return ApiResult.ok(service.batch(req));
    }

    /**
     * POST /api/admin/problems/kp/convert-difficulty —— 已标注题按难度重算 basic/adv。
     *
     * <p>{@code dryRun} 默认 true；{@code difficulty IS NULL} 跳过。</p>
     */
    @PostMapping("/kp/convert-difficulty")
    public ApiResult<DifficultyConvertVO> convertDifficulty(@RequestBody(required = false) DifficultyConvertRequest req) {
        boolean dryRun = req == null || !Boolean.FALSE.equals(req.getDryRun());
        return ApiResult.ok(dryRun ? service.previewConvert(req) : service.applyConvert(req));
    }

    /** GET /api/admin/problems/{id}/kp —— 查某题标注。 */
    @GetMapping("/{id}/kp")
    public ApiResult<ProblemKpVO> get(@PathVariable Long id) {
        return ApiResult.ok(service.get(id));
    }

    /** PUT /api/admin/problems/{id}/kp —— 设置某题标注（body: kpId / level）。 */
    @PutMapping("/{id}/kp")
    public ApiResult<ProblemKpVO> set(@PathVariable Long id, @RequestBody ProblemKpUpsertRequest req) {
        return ApiResult.ok(service.set(id, req));
    }

    /** DELETE /api/admin/problems/{id}/kp —— 取消某题标注。 */
    @DeleteMapping("/{id}/kp")
    public ApiResult<Void> remove(@PathVariable Long id) {
        service.remove(id);
        return ApiResult.ok(null);
    }
}
