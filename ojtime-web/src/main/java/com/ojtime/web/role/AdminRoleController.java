package com.ojtime.web.role;

import com.ojtime.web.auth.perm.PermCatalog;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.role.dto.RoleAssignRequest;
import com.ojtime.web.role.dto.RoleUpsertRequest;
import com.ojtime.web.role.dto.RoleVO;
import com.ojtime.web.role.dto.UserRolesVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 角色管理接口（阶段31，管理员专属）。
 *
 * <p>路径挂在 {@code /api/admin/**} 下（SecurityConfig 限定教师/管理员），
 * 且每个方法都显式校验权限点 {@link PermKeys#ROLE_MANAGE}（admin 起），
 * 因此教师访问也会得到 403。</p>
 *
 * <ul>
 *   <li>{@code GET    /api/admin/roles} 角色列表（权限点数 / 绑定用户数 / 内置标记）</li>
 *   <li>{@code POST   /api/admin/roles} 新建角色</li>
 *   <li>{@code PUT    /api/admin/roles/{id}} 编辑角色（阶段34：内置角色同样可自由编辑）</li>
 *   <li>{@code DELETE /api/admin/roles/{id}} 删除角色（阶段34：内置角色同样可删除；返回影响用户数）</li>
 *   <li>{@code GET    /api/admin/permissions} 全部权限点（分组 + 中文名）</li>
 *   <li>{@code GET    /api/admin/users/{id}/roles} 某用户的角色</li>
 *   <li>{@code PUT    /api/admin/users/{id}/roles} 全量设置某用户的角色</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminRoleController {

    @GetMapping("/roles/{id}/users")
    public ApiResult<List<com.ojtime.web.role.dto.RoleUserVO>> roleUsers(@PathVariable Long id,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") int page) {
        PermissionService.requireAny(PermKeys.ROLE_MANAGE, PermKeys.USER_ROLE_ASSIGN);
        return ApiResult.ok(roleService.listRoleUsers(id, page));
    }

    private final RoleService roleService;

    public AdminRoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    /** GET /api/admin/roles 角色列表。 */
    @GetMapping("/roles")
    public ApiResult<List<RoleVO>> list() {
        PermissionService.requireAny(PermKeys.ROLE_MANAGE, PermKeys.USER_ROLE_ASSIGN);
        return ApiResult.ok(roleService.list());
    }

    /** POST /api/admin/roles 新建角色。 */
    @PostMapping("/roles")
    public ApiResult<RoleVO> create(@RequestBody RoleUpsertRequest req) {
        PermissionService.require(PermKeys.ROLE_MANAGE);
        return ApiResult.ok(roleService.create(req));
    }

    /** PUT /api/admin/roles/{id} 编辑角色。 */
    @PutMapping("/roles/{id}")
    public ApiResult<RoleVO> update(@PathVariable Long id, @RequestBody RoleUpsertRequest req) {
        PermissionService.require(PermKeys.ROLE_MANAGE);
        return ApiResult.ok(roleService.update(id, req));
    }

    /** DELETE /api/admin/roles/{id} 删除角色（阶段34：内置角色同样可删除）。返回受影响用户数。 */
    @DeleteMapping("/roles/{id}")
    public ApiResult<Long> delete(@PathVariable Long id) {
        PermissionService.require(PermKeys.ROLE_MANAGE);
        return ApiResult.ok(roleService.delete(id));
    }

    /** GET /api/admin/permissions 全部权限点（分组 + 中文名）。 */
    @GetMapping("/permissions")
    public ApiResult<List<PermCatalog.PermGroup>> permissions() {
        PermissionService.require(PermKeys.ROLE_MANAGE);
        return ApiResult.ok(roleService.permissionCatalog());
    }

    /** GET /api/admin/users/{id}/roles 某用户的角色。 */
    @GetMapping("/users/{id}/roles")
    public ApiResult<UserRolesVO> userRoles(@PathVariable Long id) {
        PermissionService.requireAny(PermKeys.ROLE_MANAGE, PermKeys.USER_ROLE_ASSIGN);
        return ApiResult.ok(roleService.getUserRoles(id));
    }

    /** PUT /api/admin/users/{id}/roles 全量设置某用户的角色。 */
    @PutMapping("/users/{id}/roles")
    public ApiResult<UserRolesVO> setUserRoles(@PathVariable Long id,
                                               @RequestBody RoleAssignRequest req) {
        PermissionService.requireAny(PermKeys.ROLE_MANAGE, PermKeys.USER_ROLE_ASSIGN);
        return ApiResult.ok(roleService.setUserRoles(id, req));
    }
}
