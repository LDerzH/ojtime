package com.ojtime.web.studio;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.role.RolePermissionResolver;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站长专属 Studio 运行状态接口。
 */
@RestController
@RequestMapping("/api/admin/studio")
public class StudioAdminController {
    private final StudioService studioService;
    private final RolePermissionResolver rolePermissionResolver;

    public StudioAdminController(StudioService studioService,
                                 RolePermissionResolver rolePermissionResolver) {
        this.studioService = studioService;
        this.rolePermissionResolver = rolePermissionResolver;
    }

    @GetMapping("/status")
    public ApiResult<StudioService.Status> status() {
        if (!rolePermissionResolver.isOwner(AuthUtils.requireUser().id())) {
            throw new AccessDeniedException("仅站点所有者可查看 Studio 运行状态");
        }
        return ApiResult.ok(studioService.workerStatus());
    }
}
