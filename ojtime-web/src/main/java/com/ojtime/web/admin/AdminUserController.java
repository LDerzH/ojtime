package com.ojtime.web.admin;

import com.ojtime.web.admin.dto.AdminUserCreateRequest;
import com.ojtime.web.admin.dto.AdminUserPageVO;
import com.ojtime.web.admin.dto.AdminUserUpdateRequest;
import com.ojtime.web.admin.dto.AdminUserVO;
import com.ojtime.web.admin.dto.AdminUserDetailVO;
import com.ojtime.web.admin.dto.BatchGradeRequest;
import com.ojtime.web.admin.dto.BatchGradeResultVO;
import com.ojtime.web.admin.dto.BatchRolesRequest;
import com.ojtime.web.admin.dto.BatchRolesResultVO;
import com.ojtime.web.admin.dto.ResetPasswordRequest;
import com.ojtime.web.auth.dto.RenameUsernameRequest;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.role.RoleService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 学生名册接口（阶段25：年级分组 + 实名）。
 *
 * <p>挂在 {@code /api/admin/users} 下。SecurityConfig 已把 {@code /api/admin/**}
 * 限制为教师/管理员；本组接口在 service 层进一步校验权限点：读（列表/年级）需
 * {@link com.ojtime.web.auth.perm.PermKeys#USER_VIEW}，写（修改/批量设年级）需
 * {@link com.ojtime.web.auth.perm.PermKeys#USER_MANAGE}，因此教师调用返回 403。</p>
 */
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;
    private final RoleService roleService;

    public AdminUserController(AdminUserService adminUserService, RoleService roleService) {
        this.adminUserService = adminUserService;
        this.roleService = roleService;
    }

    /**
     * GET /api/admin/users?page&size&keyword&grade&gradeId&clazzId&role&roleId&unverified&campusId 分页名册。
     *
     * <p>多校区 R7：{@code campusId} 按校区筛选（校区级管理员恒看本校区，校级 {@code user.view.school} 可任选）。</p>
     *
     * <p>年级筛选（阶段97）：优先 {@code gradeId}（年级字典 id，推荐）；未指定时回退旧文本参数
     * {@code grade}（按启用年级字典名解析为 id 过滤，解析不到再退化为文本精确匹配）。</p>
     *
     * <p>角色筛选：优先 {@code roleId}（真实角色 id，阶段39）；未指定时回退旧档位语义
     * {@code role=student/teacher/admin}（兼容既有调用）。</p>
     */
    @GetMapping
    public ApiResult<AdminUserPageVO> list(@RequestParam(defaultValue = "1") long page,
                                           @RequestParam(defaultValue = "20") long size,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) String grade,
                                           @RequestParam(required = false) Long gradeId,
                                           @RequestParam(required = false) Long clazzId,
                                           @RequestParam(required = false) String role,
                                           @RequestParam(required = false) Long roleId,
                                           @RequestParam(required = false) Boolean unverified,
                                           @RequestParam(required = false) Long campusId) {
        return ApiResult.ok(adminUserService.list(page, size, keyword, grade, gradeId, clazzId, role, roleId,
                unverified, campusId));
    }

    /**
     * GET /api/admin/users/grades 年级取值列表（阶段97：改为返回年级字典的启用项名称）。
     *
     * <p>历史语义为 {@code users.grade} 文本去重，但该列已停用且全空 → 返回值恒为空。
     * 现改取年级字典启用项名称（升序），供「批量设年级」下拉使用；保持 {@code String[]} 形状向后兼容。</p>
     */
    /** GET /api/admin/users/{id}/detail 用户完整详情（点用户名弹窗用）。 */
    @GetMapping("/{id}/detail")
    public ApiResult<AdminUserDetailVO> detail(@PathVariable Long id) {
        return ApiResult.ok(adminUserService.detail(id));
    }

    @GetMapping("/grades")
    public ApiResult<List<String>> grades() {
        return ApiResult.ok(adminUserService.grades());
    }

    /**
     * POST /api/admin/users 管理员单个添加用户（阶段38：前端填表，不走 CSV）。
     *
     * <p>body：{@code {username, email, password?, realname?, grade?}}。字段规则与注册一致；
     * 密码留空 → 默认密码 123456；自动挂内置「学生」角色；用户名/邮箱冲突 → 400。
     * 需权限点 {@link com.ojtime.web.auth.perm.PermKeys#USER_MANAGE}。</p>
     */
    @PostMapping
    public ApiResult<AdminUserVO> create(@RequestBody AdminUserCreateRequest req) {
        return ApiResult.ok(adminUserService.create(req));
    }

    /**
     * PUT /api/admin/users/{id} 修改 实名 / 年级 / 状态 / 校区（不动密码与权限）。
     *
     * <p>多校区 R7：{@code campusId} + {@code clearPlacement} 支持给已有用户改校区；
     * 改校区默认同时清空年级/班级，传 {@code clearPlacement=false} 可保留（须仍属目标校区）。</p>
     */
    @PutMapping("/{id}")
    public ApiResult<AdminUserVO> update(@PathVariable Long id,
                                         @RequestBody AdminUserUpdateRequest req) {
        return ApiResult.ok(adminUserService.update(id, req));
    }

    /**
     * PUT /api/admin/users/{id}/password 重置指定用户密码（权限点 user.manage）。
     *
     * <p>body：{@code { newPassword }}。管理员无需提供原密码；站点所有者账号不可被重置（400）。</p>
     */
    @PutMapping("/{id}/password")
    public ApiResult<Void> resetPassword(@PathVariable Long id,
                                         @RequestBody ResetPasswordRequest req) {
        adminUserService.resetPassword(id, req);
        return ApiResult.ok(null);
    }

    /**
     * PUT /api/admin/users/{id}/rename 管理员修改指定用户用户名（权限点 user.manage，阶段145）。
     *
     * <p>body：{@code { newUsername }}。管理员特权：<b>不扣费、不消耗免费机会、不受 7 天冷却限制</b>，
     * 但仍做格式 / 禁用名 / 唯一性校验。写入审计 {@code admin.username.change}。</p>
     */
    @PutMapping("/{id}/rename")
    public ApiResult<AdminUserVO> rename(@PathVariable Long id,
                                         @RequestBody RenameUsernameRequest req) {
        return ApiResult.ok(adminUserService.rename(id, req));
    }

    /**
     * POST /api/admin/users/batch-grade 批量设置年级（逐人结果，幂等）。
     */
    @PostMapping("/batch-grade")
    public ApiResult<BatchGradeResultVO> batchGrade(@RequestBody BatchGradeRequest req) {
        return ApiResult.ok(adminUserService.batchGrade(
                req == null ? null : req.getUsernames(),
                req == null ? null : req.getGrade()));
    }

    /**
     * PUT /api/admin/users/batch-roles 批量设置用户角色（阶段42，追加 / 覆盖）。
     *
     * <p>body：{@code {userIds:[...], roleIds:[...], mode:"append"|"replace"}}。权限点
     * 角色管理或角色分配。站点所有者和系统账号
     * 一律跳过、角色不变并在结果 {@code skipped} 中标注。</p>
     */
    @PutMapping("/batch-roles")
    public ApiResult<BatchRolesResultVO> batchRoles(@RequestBody BatchRolesRequest req) {
        return ApiResult.ok(roleService.batchSetRoles(req));
    }
}
