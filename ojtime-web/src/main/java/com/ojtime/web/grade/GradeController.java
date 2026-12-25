package com.ojtime.web.grade;

import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.dto.ClazzBriefVO;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.grade.dto.GradeUpsertRequest;
import com.ojtime.web.grade.dto.GradeVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 年级字典接口（阶段49）。
 *
 * <ul>
 *   <li>{@code GET    /api/grades}        启用中的年级（下拉用；任意登录用户）</li>
 *   <li>{@code GET    /api/grades/{id}/classes} 某年级下的教学班简要列表（实名表单「选班级」用；任意登录用户）</li>
 *   <li>{@code GET    /api/admin/grades}  全部年级（管理页；需 {@code grade.manage}）</li>
 *   <li>{@code POST   /api/admin/grades}  新建年级（需 grade.manage）</li>
 *   <li>{@code PUT    /api/admin/grades/{id}} 编辑年级（需 grade.manage）</li>
 *   <li>{@code DELETE /api/admin/grades/{id}} 删除年级（需 grade.manage；被引用时拒绝）</li>
 * </ul>
 *
 * <p>{@code /api/admin/grades/**} 在 SecurityConfig 有专门的 URL 闸门（放行持有
 * grade.manage 或 system.setting 的用户），具体权限点仍由 {@link GradeService} 校验。</p>
 */
@RestController
public class GradeController {

    private final GradeService gradeService;
    private final ClazzService clazzService;

    public GradeController(GradeService gradeService, ClazzService clazzService) {
        this.gradeService = gradeService;
        this.clazzService = clazzService;
    }

    /** GET /api/grades 启用中的年级（下拉用）。 */
    @GetMapping("/api/grades")
    public ApiResult<List<GradeVO>> listEnabled(
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long campusId) {
        return ApiResult.ok(gradeService.listEnabled(campusId));
    }

    /**
     * GET /api/grades/{id}/classes 某年级下的教学班简要列表（实名认证「选班级」用）。
     *
     * <p>任意登录用户可调（含未通过实名者），仅返回 id/名称/年级。</p>
     */
    @GetMapping("/api/grades/{id}/classes")
    public ApiResult<List<ClazzBriefVO>> listClasses(@PathVariable Long id) {
        return ApiResult.ok(clazzService.listBriefByGrade(id));
    }

    /** GET /api/admin/grades 全部年级（管理页）。 */
    @GetMapping("/api/admin/grades")
    public ApiResult<List<GradeVO>> listAll(
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long campusId) {
        return ApiResult.ok(gradeService.listAll(campusId));
    }

    /** POST /api/admin/grades 新建年级。 */
    @PostMapping("/api/admin/grades")
    public ApiResult<GradeVO> create(@RequestBody GradeUpsertRequest req) {
        return ApiResult.ok(gradeService.create(req));
    }

    /** PUT /api/admin/grades/{id} 编辑年级。 */
    @PutMapping("/api/admin/grades/{id}")
    public ApiResult<GradeVO> update(@PathVariable Long id, @RequestBody GradeUpsertRequest req) {
        return ApiResult.ok(gradeService.update(id, req));
    }

    /** DELETE /api/admin/grades/{id} 删除年级。 */
    @DeleteMapping("/api/admin/grades/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        gradeService.delete(id);
        return ApiResult.ok(null);
    }
}
