package com.ojtime.web.badge;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.badge.dto.AdminBadgeVO;
import com.ojtime.web.badge.dto.BadgeGrantRequest;
import com.ojtime.web.badge.dto.BadgeGrantResultVO;
import com.ojtime.web.badge.dto.BadgeUpsertRequest;
import com.ojtime.web.common.ApiResult;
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
 * 徽章管理接口（阶段22，管理员专属）。
 *
 * <p>路径挂在 {@code /api/admin/**} 下（SecurityConfig 限定教师/管理员），
 * 且每个方法都显式校验权限点 {@link PermKeys#BADGE_MANAGE}（admin 起），
 * 因此教师访问也会得到 403。</p>
 *
 * <ul>
 *   <li>{@code GET    /api/admin/badges} 全部徽章 + 获得人数</li>
 *   <li>{@code POST   /api/admin/badges} 新建自定义徽章</li>
 *   <li>{@code PUT    /api/admin/badges/{key}} 编辑徽章（key 不可改）</li>
 *   <li>{@code DELETE /api/admin/badges/{key}} 删除自定义徽章（内置禁删）</li>
 *   <li>{@code POST   /api/admin/badges/{key}/grant} 按用户名批量授予</li>
 *   <li>{@code POST   /api/admin/badges/{key}/revoke} 按用户名批量收回</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/badges")
public class AdminBadgeController {

    private final BadgeService badgeService;

    public AdminBadgeController(BadgeService badgeService) {
        this.badgeService = badgeService;
    }

    /** GET /api/admin/badges 全部徽章（含内置标记与获得人数）。 */
    @GetMapping
    public ApiResult<List<AdminBadgeVO>> list() {
        PermissionService.require(PermKeys.BADGE_MANAGE);
        return ApiResult.ok(badgeService.adminList());
    }

    /** POST /api/admin/badges 新建自定义徽章。 */
    @PostMapping
    public ApiResult<AdminBadgeVO> create(@RequestBody BadgeUpsertRequest req) {
        PermissionService.require(PermKeys.BADGE_MANAGE);
        return ApiResult.ok(badgeService.create(req));
    }

    /** PUT /api/admin/badges/{key} 编辑徽章（key 不可改）。 */
    @PutMapping("/{key}")
    public ApiResult<AdminBadgeVO> update(@PathVariable String key, @RequestBody BadgeUpsertRequest req) {
        PermissionService.require(PermKeys.BADGE_MANAGE);
        return ApiResult.ok(badgeService.update(key, req));
    }

    /** DELETE /api/admin/badges/{key} 删除自定义徽章（内置禁删）。 */
    @DeleteMapping("/{key}")
    public ApiResult<Void> delete(@PathVariable String key) {
        PermissionService.require(PermKeys.BADGE_MANAGE);
        badgeService.delete(key);
        return ApiResult.ok(null);
    }

    /** POST /api/admin/badges/{key}/grant 按用户名批量授予（幂等）。 */
    @PostMapping("/{key}/grant")
    public ApiResult<BadgeGrantResultVO> grant(@PathVariable String key,
                                               @RequestBody BadgeGrantRequest req) {
        PermissionService.require(PermKeys.BADGE_MANAGE);
        return ApiResult.ok(badgeService.grant(key, req == null ? null : req.getUsernames()));
    }

    /** POST /api/admin/badges/{key}/revoke 按用户名批量收回（幂等）。 */
    @PostMapping("/{key}/revoke")
    public ApiResult<BadgeGrantResultVO> revoke(@PathVariable String key,
                                                @RequestBody BadgeGrantRequest req) {
        PermissionService.require(PermKeys.BADGE_MANAGE);
        return ApiResult.ok(badgeService.revoke(key, req == null ? null : req.getUsernames()));
    }
}
