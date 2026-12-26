package com.ojtime.web.studio;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import org.springframework.security.access.AccessDeniedException;
import com.ojtime.web.role.RolePermissionResolver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站长专属 Studio 运行状态接口。
 */
@RestController
@RequestMapping("/api/admin/studio")
public class StudioAdminController {
    private final StudioPracticeController studioController;
    private final RolePermissionResolver rolePermissionResolver;

    public StudioAdminController(StudioPracticeController studioController,
                                 RolePermissionResolver rolePermissionResolver) {
        this.studioController = studioController;
        this.rolePermissionResolver = rolePermissionResolver;
    }

    @GetMapping("/status")
    public ApiResult<StudioPracticeController.Status> status() {
        if (!rolePermissionResolver.isOwner(AuthUtils.requireUser().id())) {
            throw new AccessDeniedException("仅站点所有者可查看 Studio 运行状态");
        }
        return ApiResult.ok(studioController.workerStatus());
    }
}
