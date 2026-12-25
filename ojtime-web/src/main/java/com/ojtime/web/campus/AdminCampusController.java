package com.ojtime.web.campus;

import com.ojtime.web.campus.dto.CampusUpsertRequest;
import com.ojtime.web.campus.dto.CampusVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 校区接口（多校区改造 P1）。
 *
 * <ul>
 *   <li>{@code GET    /api/campuses}        启用中的校区（下拉用；任意登录用户）</li>
 *   <li>{@code GET    /api/admin/campuses}  全部校区（管理页；需 {@code campus.manage}）</li>
 *   <li>{@code POST   /api/admin/campuses}  新建校区（需 campus.manage）</li>
 *   <li>{@code PUT    /api/admin/campuses/{id}} 编辑校区（需 campus.manage）</li>
 *   <li>{@code DELETE /api/admin/campuses/{id}} 删除校区（需 campus.manage；被引用时拒绝）</li>
 * </ul>
 *
 * <p>{@code /api/admin/**} 有总闸门（任意管理类权限点）。{@code campus.manage} 属管理类，
 * 故能通过总闸门；具体权限点仍由 {@link CampusService} 校验。</p>
 */
@RestController
public class AdminCampusController {

    private final CampusService campusService;

    public AdminCampusController(CampusService campusService) {
        this.campusService = campusService;
    }

    /** GET /api/campuses 启用中的校区（下拉用）。 */
    @GetMapping("/api/campuses")
    public ApiResult<List<CampusVO>> listEnabled() {
        return ApiResult.ok(campusService.listEnabled());
    }

    /** GET /api/admin/campuses 全部校区（管理页）。 */
    @GetMapping("/api/admin/campuses")
    public ApiResult<List<CampusVO>> listAll() {
        return ApiResult.ok(campusService.listAll());
    }

    /** POST /api/admin/campuses 新建校区。 */
    @PostMapping("/api/admin/campuses")
    public ApiResult<CampusVO> create(@RequestBody CampusUpsertRequest req) {
        return ApiResult.ok(campusService.create(req));
    }

    /** PUT /api/admin/campuses/{id} 编辑校区。 */
    @PutMapping("/api/admin/campuses/{id}")
    public ApiResult<CampusVO> update(@PathVariable Long id, @RequestBody CampusUpsertRequest req) {
        return ApiResult.ok(campusService.update(id, req));
    }

    /** DELETE /api/admin/campuses/{id} 删除校区。 */
    @DeleteMapping("/api/admin/campuses/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        campusService.delete(id);
        return ApiResult.ok(null);
    }
}
