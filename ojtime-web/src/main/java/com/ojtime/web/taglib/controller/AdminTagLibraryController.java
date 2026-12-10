package com.ojtime.web.taglib.controller;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.taglib.service.TagLibraryService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 标签库管理接口（挂 {@code /api/admin/tag-library}）。
 * 挂载/摘除题目标签需管理员权限点 {@link PermKeys#PROBLEM_TAG_MANAGE}。
 */
@RestController
@RequestMapping("/api/admin/tag-library")
public class AdminTagLibraryController {

    private final TagLibraryService service;

    public AdminTagLibraryController(TagLibraryService service) {
        this.service = service;
    }

    /** POST /api/admin/tag-library/problems/{id} 批量挂标签（body: {"tagIds":[23,28]}）。 */
    @PostMapping("/problems/{id}")
    public ApiResult<Integer> attach(@PathVariable Long id, @RequestBody Map<String, List<Long>> body) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护题目标签");
        List<Long> ids = body == null ? null : body.get("tagIds");
        return ApiResult.ok(service.attach(id, ids));
    }

    /** DELETE /api/admin/tag-library/problems/{id}/tags/{tagId} 摘除某标签。 */
    @DeleteMapping("/problems/{id}/tags/{tagId}")
    public ApiResult<Integer> detach(@PathVariable Long id, @PathVariable Long tagId) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护题目标签");
        return ApiResult.ok(service.detach(id, tagId));
    }
}
