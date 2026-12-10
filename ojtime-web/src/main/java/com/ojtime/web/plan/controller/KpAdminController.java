package com.ojtime.web.plan.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.plan.dto.KpImportRequest;
import com.ojtime.web.plan.dto.KpImportVO;
import com.ojtime.web.plan.dto.KpSortRequest;
import com.ojtime.web.plan.dto.KpUpsertRequest;
import com.ojtime.web.plan.dto.KpVO;
import com.ojtime.web.plan.service.KpImportService;
import com.ojtime.web.plan.service.KpService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 学习规划 · 教练端知识点维护（B2）。
 *
 * <p>URL 层已由 {@code SecurityConfig} 对 {@code /api/admin/kps/**} 放行
 * （{@code plan.kp.manage} 或 {@code plan.board.view}），细粒度权限在 service 层：
 * 读 = kp.manage 或 board.view；写 = kp.manage；标签导入 = label.manage（站长口径）。</p>
 */
@RestController
@RequestMapping("/api/admin/kps")
public class KpAdminController {

    private final KpService kpService;
    private final KpImportService kpImportService;

    public KpAdminController(KpService kpService, KpImportService kpImportService) {
        this.kpService = kpService;
        this.kpImportService = kpImportService;
    }

    /**
     * GET /api/admin/kps —— 全量知识点（含题数统计与前置边）。
     *
     * @param withCount  是否统计题数/学生状态数（默认 true）
     * @param withPrereq 是否带前置（默认 true）
     */
    @GetMapping
    public ApiResult<List<KpVO>> list(@RequestParam(defaultValue = "true") boolean withCount,
                                      @RequestParam(defaultValue = "true") boolean withPrereq) {
        return ApiResult.ok(kpService.list(withCount, withPrereq));
    }

    /** POST /api/admin/kps —— 新增知识点（body: name / sortOrder / prereqKpIds）。 */
    @PostMapping
    public ApiResult<KpVO> create(@RequestBody KpUpsertRequest req) {
        return ApiResult.ok(kpService.create(req));
    }

    /** PUT /api/admin/kps/{id} —— 改名 / 排序 / 全量替换前置（带去环检测）。 */
    @PutMapping("/{id}")
    public ApiResult<KpVO> update(@PathVariable Long id, @RequestBody KpUpsertRequest req) {
        return ApiResult.ok(kpService.update(id, req));
    }

    /** DELETE /api/admin/kps/{id} —— 软删；有标注/学生状态/讲授引用时拒绝。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        kpService.delete(id);
        return ApiResult.ok(null);
    }

    /** PUT /api/admin/kps/{id}/sort —— 单个排序号调整。 */
    @PutMapping("/{id}/sort")
    public ApiResult<Void> updateSort(@PathVariable Long id, @RequestBody Map<String, Integer> body) {
        kpService.updateSort(id, body == null ? null : body.get("sortOrder"));
        return ApiResult.ok(null);
    }

    /** PUT /api/admin/kps/sort —— 批量排序号调整（body: items[{id,sortOrder}]）。 */
    @PutMapping("/sort")
    public ApiResult<Map<String, Object>> updateSortBatch(@RequestBody KpSortRequest req) {
        int n = kpService.updateSortBatch(req);
        return ApiResult.ok(Map.of("updated", n));
    }

    /**
     * POST /api/admin/kps/import-from-tags —— 从标签库导入知识点。
     *
     * <p>{@code dryRun} 默认 true：走只读预览（不写审计）；显式传 false 才落库
     * （单事务 + 审计）。两者返回结构完全一致，便于前端直接比对。</p>
     */
    @PostMapping("/import-from-tags")
    public ApiResult<KpImportVO> importFromTags(@RequestBody(required = false) KpImportRequest req) {
        boolean dryRun = req == null || !Boolean.FALSE.equals(req.getDryRun());
        return ApiResult.ok(dryRun ? kpImportService.preview(req) : kpImportService.apply(req));
    }
}
