package com.ojtime.web.teachplan;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.teachplan.dto.ClazzPlanComparisonVO;
import com.ojtime.web.teachplan.dto.TeachPlanCopyRequest;
import com.ojtime.web.teachplan.dto.TeachPlanCreateRequest;
import com.ojtime.web.teachplan.dto.TeachPlanImportResultVO;
import com.ojtime.web.teachplan.dto.TeachPlanSaveStagesRequest;
import com.ojtime.web.teachplan.dto.TeachPlanUpdateRequest;
import com.ojtime.web.teachplan.dto.TeachPlanVO;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 教学计划接口（155 Slice1）：{@code /api/teach-plans}。
 *
 * <p>权限：教师/管理员（{@code train.manage}），校验在 service 层。</p>
 */
@RestController
@RequestMapping("/api/teach-plans")
public class TeachPlanController {

    private final TeachPlanService service;

    public TeachPlanController(TeachPlanService service) {
        this.service = service;
    }

    /** GET /api/teach-plans 我可见的教学计划（站点共享 + 我创建的）。 */
    @GetMapping
    public ApiResult<List<TeachPlanVO>> list() {
        return ApiResult.ok(service.list());
    }

    /** POST /api/teach-plans 新建（空计划）。 */
    @PostMapping
    public ApiResult<TeachPlanVO> create(@RequestBody TeachPlanCreateRequest req) {
        return ApiResult.ok(service.create(req));
    }

    /** GET /api/teach-plans/{id} 详情（含全部阶段）。 */
    @GetMapping("/{id}")
    public ApiResult<TeachPlanVO> detail(@PathVariable Long id) {
        return ApiResult.ok(service.detail(id));
    }

    /** PUT /api/teach-plans/{id} 改标题/年级/学期/说明。 */
    @PutMapping("/{id}")
    public ApiResult<TeachPlanVO> update(@PathVariable Long id, @RequestBody TeachPlanUpdateRequest req) {
        return ApiResult.ok(service.update(id, req));
    }

    /** DELETE /api/teach-plans/{id} 软删。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok(null);
    }

    /** PUT /api/teach-plans/{id}/stages 整体保存阶段列表（新增/改/删/排序）。 */
    @PutMapping("/{id}/stages")
    public ApiResult<TeachPlanVO> saveStages(@PathVariable Long id,
                                             @RequestBody TeachPlanSaveStagesRequest req) {
        return ApiResult.ok(service.saveStages(id, req));
    }

    /** POST /api/teach-plans/import 导入（multipart：file + 可选 planId/title/gradeId/term/dryRun）。 */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<TeachPlanImportResultVO> importPlan(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "planId", required = false) Long planId,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "gradeId", required = false) Long gradeId,
            @RequestParam(value = "term", required = false) String term,
            @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean dryRun) {
        return ApiResult.ok(service.importPlan(file, planId, title, gradeId, term, dryRun));
    }

    /** GET /api/teach-plans/import/template 下载导入模板（xlsx）。 */
    @GetMapping("/import/template")
    public ResponseEntity<byte[]> template() {
        byte[] body = service.template();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("application",
                "vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("教学计划导入模板.xlsx", StandardCharsets.UTF_8)
                .build());
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    /** POST /api/teach-plans/{id}/copy 复制一份新计划（含全部阶段，157 Slice3）。 */
    @PostMapping("/{id}/copy")
    public ApiResult<TeachPlanVO> copy(@PathVariable Long id,
                                       @RequestBody(required = false) TeachPlanCopyRequest req) {
        return ApiResult.ok(service.copy(id, req));
    }

    /** GET /api/teach-plans/{id}/export 导出为 xlsx（与导入模板同结构，157 Slice3）。 */
    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable Long id) {
        byte[] body = service.exportWorkbook(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("application",
                "vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("教学计划.xlsx", StandardCharsets.UTF_8)
                .build());
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    /** GET /api/teach-plans/{id}/clazz-comparison 多班对比（157 Slice3）。 */
    @GetMapping("/{id}/clazz-comparison")
    public ApiResult<ClazzPlanComparisonVO> clazzComparison(@PathVariable Long id) {
        return ApiResult.ok(service.clazzComparison(id));
    }
}
