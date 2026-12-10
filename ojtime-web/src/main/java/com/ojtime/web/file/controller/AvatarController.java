package com.ojtime.web.file.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.file.service.AvatarService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 头像接口（135）。
 *
 * <ul>
 *   <li>{@code PUT /api/auth/me/avatar} —— 上传并设为我的头像（multipart {@code file}，scope=avatar）</li>
 *   <li>{@code DELETE /api/auth/me/avatar} —— 清除头像</li>
 * </ul>
 *
 * <p>落 {@code anyRequest().authenticated()}（需登录）；上传复用 {@code file.upload} 权限与全套安全校验。</p>
 */
@RestController
@RequestMapping("/api/auth/me/avatar")
public class AvatarController {

    private final AvatarService avatarService;

    public AvatarController(AvatarService avatarService) {
        this.avatarService = avatarService;
    }

    /** 上传并设为头像，返回 {@code {avatarUrl, fileId}}。 */
    @PutMapping
    public ApiResult<Map<String, Object>> set(@RequestParam("file") MultipartFile file) {
        CurrentUser cu = PermissionService.require(PermKeys.FILE_UPLOAD, "无权限上传头像");
        return ApiResult.ok(avatarService.setAvatar(cu.id(), file));
    }

    /** 清除头像。 */
    @DeleteMapping
    public ApiResult<Void> clear() {
        CurrentUser cu = AuthUtils.requireUser();
        avatarService.clearAvatar(cu.id());
        return ApiResult.ok(null);
    }
}
